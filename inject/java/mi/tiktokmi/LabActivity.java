package mi.tiktokmi;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextWatcher;
import android.text.method.LinkMovementMethod;
import android.text.style.ClickableSpan;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.MediaController;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.VideoView;
import java.io.File;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** A self-contained, account-scoped home for saved laboratory material. */
public final class LabActivity extends Activity {
    private static final int EXPORT_SRT = 6213;
    private String scope = "", page = "library", recordId = "", query = "", filter = "all", tag = "";
    private boolean visual, resumed, autoSummary, recordBuilt, waitingForSubtitles;
    private boolean loading, reloadPending;
    private int generation, savedPosition, keyRevision;
    private LinearLayout shell, body, cards, tagsRow, answerBody, messagesBody, subtitlesBody, videoBody;
    private TextView statusText, subtitleHint, currentCaption, storageText, recordTitle;
    private TextView screenshotHint, summaryHint;
    private CheckBox screenshotToggle;
    private ProgressBar progress;
    private ImageButton cancelButton, retryButton;
    private EditText question, keyField;
    private VideoView player;
    private File playerFile;
    private LabRecord record;
    private String pendingExportScope = "", pendingExportId = "";
    private android.app.AlertDialog recordDialog;
    private List<LabRecord> records = new ArrayList<>();
    private Set<String> offline = new LinkedHashSet<>();
    private String renderedAnswer = "", renderedMessages = "";
    private final ArrayList<String> backPages = new ArrayList<>(), backIds = new ArrayList<>();
    private final Runnable listener = () -> {
        if (!resumed) return;
        if (!scope.equals(LabPlayback.scope())) { resetAccount(); return; }
        if ("library".equals(page)) loadLibrary();
        else if ("detail".equals(page) || "ai".equals(page)) { paintStatus(); loadRecord(false); }
    };
    private final Runnable ticker = new Runnable() {
        public void run() {
            if (!resumed || player == null) return;
            try {
                long position = player.getCurrentPosition();
                int index = record == null ? -1 : LabCue.index(record.cues, position);
                String value = index < 0 ? "" : cueText(record.cues.get(index));
                if (currentCaption != null && !value.contentEquals(currentCaption.getText())) currentCaption.setText(value);
            } catch (RuntimeException ignored) { }
            Lab.MAIN.postDelayed(this, 250);
        }
    };

    @Override public void onCreate(Bundle state) {
        setTheme(LabUi.night(this)?android.R.style.Theme_Material_NoActionBar:android.R.style.Theme_Material_Light_NoActionBar);
        super.onCreate(state);
        Window window = getWindow();
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        window.setStatusBarColor(LabUi.paper(this)); window.setNavigationBarColor(Build.VERSION.SDK_INT >= 26 ? LabUi.paper(this) : LabUi.INK);
        int visibility = LabUi.night(this)?0:View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
        if (Build.VERSION.SDK_INT >= 26 && !LabUi.night(this)) visibility |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        window.getDecorView().setSystemUiVisibility(visibility);
        if (Build.VERSION.SDK_INT >= 29) { window.setStatusBarContrastEnforced(false); window.setNavigationBarContrastEnforced(false); }
        if (Build.VERSION.SDK_INT >= 29) window.getDecorView().setForceDarkAllowed(false);
        scope = LabPlayback.scope();
        if (state != null && scope.equals(state.getString("lab_scope", ""))) {
            page = safePage(state.getString("lab_page", "library")); recordId = state.getString("lab_id", "");
            visual = state.getBoolean("lab_visual", false); query = state.getString("lab_query", "");
            savedPosition = state.getInt("lab_position", 0);
            ArrayList<String> pages=state.getStringArrayList("lab_back_pages"),ids=state.getStringArrayList("lab_back_ids");
            if(pages!=null&&ids!=null&&pages.size()==ids.size())for(int i=Math.max(0,pages.size()-32);i<pages.size();i++){
                backPages.add(safePage(pages.get(i)));backIds.add(safeId(ids.get(i)));
            }
        } else acceptIntent(getIntent());
        restoreExportState(state);
        build();
    }
    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent); setIntent(intent); acceptIntent(intent); build();
    }
    private void acceptIntent(Intent intent) {
        backPages.clear();backIds.clear();
        if(!Lab.internalNavigation(intent))intent=null;
        String owner = intent == null ? null : intent.getStringExtra("scope");
        String requested = intent == null ? "library" : safePage(intent.getStringExtra("page"));
        boolean validOwner = owner == null || scope.equals(owner);
        page = validOwner ? requested : "library";
        recordId = validOwner && intent != null ? safeId(intent.getStringExtra("video_id")) : "";
        if (("ai".equals(page) || "detail".equals(page)) && recordId.isEmpty()) page = "library";
        visual = false; autoSummary = "ai".equals(page); waitingForSubtitles=false; savedPosition = 0;
    }
    private static String safePage(String value) { return "settings".equals(value) || "appearance".equals(value) || "ai".equals(value) || "detail".equals(value) ? value : "library"; }
    private static String safeId(String value) { return value == null || value.length() > 512 ? "" : value; }
    @Override protected void onResume() {
        super.onResume(); resumed = true; LabJobs.addListener(listener);
        if (!scope.equals(LabPlayback.scope())) { resetAccount(); return; }
        if ("library".equals(page)) loadLibrary();
        else if ("detail".equals(page) || "ai".equals(page)) loadRecord(false);
        if (player != null) { player.resume(); Lab.MAIN.removeCallbacks(ticker); Lab.MAIN.post(ticker); }
    }
    @Override protected void onPause() {
        if ("appearance".equals(page)) LabMenuSettings.savePending(body);
        resumed = false; LabJobs.removeListener(listener); Lab.MAIN.removeCallbacks(ticker);
        if (player != null) { try { savedPosition = player.getCurrentPosition(); player.pause(); player.suspend(); } catch (RuntimeException ignored) { } }
        super.onPause();
    }
    @Override protected void onStop() {
        if (keyField != null) keyField.setText("");
        super.onStop();
    }
    @Override protected void onDestroy() { generation++; dismissRecordDialog(); releasePlayer(); LabJobs.removeListener(listener); super.onDestroy(); }
    @Override protected void onSaveInstanceState(Bundle out) {
        out.putString("lab_scope", scope); out.putString("lab_page", page); out.putString("lab_id", recordId);
        out.putBoolean("lab_visual", visual); out.putString("lab_query", query); out.putInt("lab_position", savedPosition);
        out.putStringArrayList("lab_back_pages",backPages);out.putStringArrayList("lab_back_ids",backIds);
        saveExportState(out);
        super.onSaveInstanceState(out);
    }
    private void saveExportState(Bundle out) {
        out.putString("lab_export_scope", pendingExportScope); out.putString("lab_export_id", pendingExportId);
    }
    private void restoreExportState(Bundle state) {
        pendingExportScope = ""; pendingExportId = "";
        if (state == null || !scope.equals(state.getString("lab_export_scope", ""))) return;
        String id = safeId(state.getString("lab_export_id", ""));
        if (!id.isEmpty()) { pendingExportScope = scope; pendingExportId = id; }
    }
    @Override public void onBackPressed() {
        if(backPages.isEmpty()){super.onBackPressed();return;}
        int last=backPages.size()-1;page=backPages.remove(last);String previousId=backIds.remove(last);
        if(!recordId.equals(previousId))visual=false;
        recordId=previousId;
        autoSummary=false;waitingForSubtitles=false;savedPosition=0;build();
    }
    private void resetAccount() {
        scope = LabPlayback.scope(); query = ""; tag = ""; filter = "all"; records.clear(); offline.clear(); pendingExportScope = ""; pendingExportId = "";
        visual=false;
        backPages.clear();backIds.clear();page="library";recordId="";autoSummary=false;waitingForSubtitles=false;savedPosition=0;build();
    }
    void accountChanged(){if(!scope.equals(LabPlayback.scope()))resetAccount();}
    private void navigate(String next, String id, boolean summarize) {
        if(!page.equals(safePage(next))||!recordId.equals(id==null?"":id)){
            if(backPages.size()>=32){backPages.remove(0);backIds.remove(0);}
            backPages.add(page);backIds.add(recordId);
        }
        if (question != null) question.setText("");
        if(!recordId.equals(id==null?"":id))visual=false;
        page = safePage(next); recordId = id == null ? "" : id; autoSummary = summarize; waitingForSubtitles=false;
        savedPosition = 0; build();
    }
    private boolean active(int ticket, String owner) { return ticket == generation && owner.equals(scope) && owner.equals(LabPlayback.scope()) && !isFinishing() && !isDestroyed(); }
    private void build() {
        generation++; loading = false; reloadPending = false; dismissRecordDialog(); releasePlayer(); record = null; recordBuilt = false; renderedAnswer = ""; renderedMessages = "";
        question = null; keyField = null; statusText = null; progress = null; cancelButton = null; retryButton = null;
        screenshotHint = null; screenshotToggle = null;
        shell = LabUi.column(this); shell.setBackgroundColor(LabUi.paper(this));
        shell.setFitsSystemWindows(true);
        shell.setOnApplyWindowInsetsListener((view, insets) -> {
            view.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(), insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            return insets.consumeSystemWindowInsets();
        });
        LinearLayout header = LabUi.row(this); header.setPadding(dp(12), dp(7), dp(12), dp(7));
        header.addView(LabUi.icon(this, "back", "返回", this::onBackPressed));
        TextView title = LabUi.title(this, "appearance".equals(page) ? "菜单外观" : "settings".equals(page) ? "实验设置" : "ai".equals(page) ? "AI 解读" : "detail".equals(page) ? "视频资料" : "我的资料库");
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        if (!"settings".equals(page) && !"appearance".equals(page)) header.addView(LabUi.icon(this, "tune", "实验设置", () -> navigate("settings", "", false)));
        shell.addView(header); shell.addView(LabUi.line(this));
        body = LabUi.column(this); shell.addView(body, new LinearLayout.LayoutParams(-1, 0, 1)); setContentView(shell); shell.requestApplyInsets();
        if ("appearance".equals(page)) LabMenuSettings.build(this, body);
        else if ("settings".equals(page)) buildSettings();
        else if ("library".equals(page)) buildLibrary();
        else if ("ai".equals(page)) { buildAi(); loadRecord(true); }
        else { buildDetail(); loadRecord(true); }
    }
    private int dp(float value) { return LabUi.dp(this, value); }
    private TextView label(String value) { TextView t = LabUi.text(this, value, 12, LabUi.MUTED); t.setPadding(0, dp(9), 0, dp(7)); return t; }
    private LinearLayout scrollColumn(LinearLayout parent, boolean weighted) {
        ScrollView scroll = new ScrollView(this); scroll.setFillViewport(false); scroll.setClipToPadding(false);
        LinearLayout content = LabUi.column(this); content.setPadding(dp(20), dp(14), dp(20), dp(24)); scroll.addView(content);
        parent.addView(scroll, weighted ? new LinearLayout.LayoutParams(-1, 0, 1) : new LinearLayout.LayoutParams(-1, -1)); return content;
    }
    private TextView chip(String text, boolean selected, Runnable action) {
        TextView view = LabUi.textExact(this, text, 12, selected ? LabUi.paper(this) : LabUi.ink(this)); view.setGravity(Gravity.CENTER);
        view.setPadding(dp(14), dp(9), dp(14), dp(9)); view.setBackground(LabUi.touch(this, selected ? LabUi.ink(this) : LabUi.surface(this), 18));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2); lp.setMargins(0, 0, dp(8), dp(8)); view.setLayoutParams(lp);
        view.setFocusable(true); view.setOnClickListener(v -> action.run()); return view;
    }
    private LinearLayout horizontal(LinearLayout parent) {
        HorizontalScrollView scroll = new HorizontalScrollView(this); scroll.setHorizontalScrollBarEnabled(false);
        LinearLayout row = LabUi.row(this); scroll.addView(row); parent.addView(scroll); return row;
    }

    private void buildLibrary() {
        LinearLayout content = scrollColumn(body, false);
        if (!LabConfig.enabled(this)) {
            content.addView(LabUi.text(this, "字幕、解读和视频资料，保存在当前账号的资料库。", 14, LabUi.MUTED));
            content.addView(label("先启用浮球，再回到 TikTok 视频中使用。"));
            content.addView(LabUi.button(this, "启用实验浮球", () -> { LabConfig.setEnabled(this, true); LabConfig.prefs(this).edit().putBoolean("bubble_visible", true).apply(); Lab.refresh(this); build(); }));
        }
        EditText search = LabUi.field(this, "搜索标题、作者、标签或字幕", false); search.setText(query);
        LinearLayout.LayoutParams searchLp = new LinearLayout.LayoutParams(-1, -2); searchLp.setMargins(0, dp(14), 0, dp(14)); content.addView(search, searchLp);
        search.addTextChangedListener(new TextWatcher() { public void beforeTextChanged(CharSequence s,int a,int c,int f){} public void onTextChanged(CharSequence s,int a,int b,int c){query=s.toString();paintCards();}public void afterTextChanged(Editable e){} });
        LinearLayout filters = horizontal(content);
        for (String value : new String[]{"all", "favorites", "offline"}) filters.addView(chip(value.equals("all") ? "全部" : value.equals("favorites") ? "收藏" : "离线", value.equals(filter), () -> { filter = value; buildLibraryFilters(filters); paintCards(); }));
        tagsRow = horizontal(content); cards = LabUi.column(this); content.addView(cards); cards.addView(label("正在读取资料库…"));
        loadLibrary();
    }
    private void buildLibraryFilters(LinearLayout row) {
        row.removeAllViews(); for (String value : new String[]{"all", "favorites", "offline"}) row.addView(chip(value.equals("all") ? "全部" : value.equals("favorites") ? "收藏" : "离线", value.equals(filter), () -> { filter = value; buildLibraryFilters(row); paintCards(); }));
    }
    private boolean beginLoad() {
        if (loading) { reloadPending = true; return false; }
        loading = true; return true;
    }
    private void finishLoad(int ticket, String owner) {
        if (!active(ticket, owner)) return;
        loading = false; boolean again = reloadPending; reloadPending = false;
        if (again && resumed) reload();
    }
    private void loadLibrary() {
        if (!"library".equals(page) || !beginLoad()) return;
        final int ticket = generation; final String owner = scope; final Context app = getApplicationContext();
        if (!Lab.enqueue(() -> {
            try {
                List<LabRecord> loaded = LabStore.list(app, owner); Set<String> videos = new LinkedHashSet<>();
                for (LabRecord item : loaded) if (LabStore.offline(app, item)) videos.add(item.id);
                Lab.MAIN.post(() -> {
                    if (!active(ticket, owner) || !"library".equals(page)) return;
                    try { records = loaded; offline = videos; paintTags(); paintCards(); }
                    finally { finishLoad(ticket, owner); }
                });
            } catch (Exception e) { Lab.MAIN.post(() -> {
                if (!active(ticket, owner) || !"library".equals(page)) return;
                try { libraryLoadError(); } finally { finishLoad(ticket, owner); }
            }); }
        })) {
            loading = false; reloadPending = false; libraryLoadError();
        }
    }
    private void libraryLoadError() {
        if (cards == null) return;
        cards.removeAllViews(); cards.addView(label("暂时无法读取资料，请稍后重试。"));
        cards.addView(LabUi.button(this, "重试", this::loadLibrary));
    }
    private void paintTags() {
        if (tagsRow == null) return; tagsRow.removeAllViews(); Set<String> all = new LinkedHashSet<>(); for (LabRecord item : records) all.addAll(item.tags);
        if (!all.contains(tag)) tag = "";
        if (all.isEmpty()) return;
        tagsRow.addView(chip("所有标签", tag.isEmpty(), () -> { tag = ""; paintTags(); paintCards(); }));
        for (String value : all) tagsRow.addView(chip(value, value.equals(tag), () -> { tag = value; paintTags(); paintCards(); }));
    }
    private void paintCards() {
        if (cards == null || !"library".equals(page)) return; cards.removeAllViews(); int shown = 0;
        String needle = query.trim().toLowerCase(Locale.ROOT);
        for (LabRecord item : records) {
            if (filter.equals("favorites") && !item.favorite || filter.equals("offline") && !offline.contains(item.id) || !tag.isEmpty() && !item.tags.contains(tag)) continue;
            String haystack = item.title + "\n" + item.author + "\n" + item.tags + "\n" + item.transcript + "\n" + item.summary + "\n" + item.visualSummary;
            if (!needle.isEmpty() && !haystack.toLowerCase(Locale.ROOT).contains(needle)) continue;
            shown++; LinearLayout card = LabUi.column(this); card.setPadding(dp(14), dp(10), dp(9), dp(12)); card.setBackground(LabUi.touch(this, LabUi.surface(this), 14));
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2); params.setMargins(0, dp(6), 0, dp(8)); cards.addView(card, params);
            LinearLayout row = LabUi.row(this); TextView title = LabUi.text(this, title(item), 16, LabUi.INK); title.setMaxLines(3); row.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
            ImageButton favorite = LabUi.icon(this, "star", item.favorite ? "取消收藏" : "收藏", () -> favorite(item)); favorite.setAlpha(item.favorite ? 1f : .38f); row.addView(favorite);
            row.addView(LabUi.icon(this, "more", "资料操作", () -> more(item))); card.addView(row);
            card.addView(LabUi.text(this, (item.author.isEmpty() ? "" : "@" + item.author + "  ·  ") + LabUi.time(item.durationMs) + (offline.contains(item.id) ? "  ·  已离线" : ""), 11, LabUi.MUTED));
            String state = LabJobs.busy(item) ? LabJobs.status(item) : item.bilingualComplete() ? item.cues.size() + " 段双语字幕" : item.cues.isEmpty() ? "尚未生成字幕" : "字幕待继续";
            card.addView(label(state)); if (!item.tags.isEmpty()) card.addView(LabUi.text(this, "#" + join(item.tags, "  #"), 11, LabUi.MUTED));
            card.setOnClickListener(v -> navigate("detail", item.id, false)); card.setFocusable(true);
        }
        if (shown == 0) {
            LinearLayout empty = LabUi.column(this); empty.setGravity(Gravity.CENTER);
            empty.setPadding(dp(20), dp(44), dp(20), dp(36));
            TextView heading = LabUi.text(this, records.isEmpty() ? "资料库还是空的" : "没有找到资料", 18, LabUi.INK);
            heading.setGravity(Gravity.CENTER); empty.addView(heading);
            TextView help = label(records.isEmpty() ? "在视频中点开 Mi 浮球，生成字幕、解读或保存视频后，就会出现在这里。" : "试试其他关键词，或切换筛选条件。");
            help.setGravity(Gravity.CENTER); empty.addView(help);
            if (records.isEmpty()) empty.addView(LabUi.button(this, "去看视频", () -> Lab.openTikTok(this)));
            cards.addView(empty);
        }
    }
    private void favorite(LabRecord selected) { edit(selected, r -> r.favorite = !r.favorite, "已更新收藏"); }
    private boolean owns(LabRecord selected) {
        return selected!=null&&!isFinishing()&&!isDestroyed()&&scope.equals(selected.scope)&&scope.equals(LabPlayback.scope());
    }
    private void dismissRecordDialog() { if(recordDialog!=null){recordDialog.dismiss();recordDialog=null;} }
    private void showRecordDialog(android.app.AlertDialog.Builder builder) { dismissRecordDialog();recordDialog=builder.create();recordDialog.show(); }
    private void download(LabRecord selected) { if(owns(selected)){LabJobs.download(this,selected.copy());paintStatus();} }
    private void edit(LabRecord selected, LabStore.Editor editor, String success) {
        if(!owns(selected))return;
        final LabRecord snapshot = selected.copy(); final Context app = getApplicationContext();
        if (!Lab.enqueue(() -> { try {
            if (!snapshot.scope.equals(LabPlayback.scope())) return;
            LabStore.update(app, snapshot.scope, snapshot.id, editor);
            Lab.MAIN.post(() -> { if (owns(snapshot)) { LabUi.notice(this, success); reload(); } });
        } catch (Exception e) { Lab.MAIN.post(() -> { if (owns(snapshot)) LabUi.notice(this, "无法保存修改，请检查存储空间"); }); }
        })) LabUi.notice(this, "后台任务较多，请稍后重试");
    }
    private void reload() { if ("library".equals(page)) loadLibrary(); else if ("detail".equals(page) || "ai".equals(page)) loadRecord(false); }

    private void buildDetail() {
        LinearLayout content = scrollColumn(body, false); videoBody = LabUi.column(this); content.addView(videoBody);
        LinearLayout actions = LabUi.row(this);
        actions.addView(LabUi.icon(this, "captions", "生成或继续字幕", this::generate));
        actions.addView(LabUi.icon(this, "article", "AI 解读", () -> { if (record != null) navigate("ai", record.id, true); }));
        actions.addView(LabUi.icon(this, "star", "收藏或取消收藏", () -> { if (record != null) favorite(record); }));
        actions.addView(LabUi.icon(this, "more", "资料操作", () -> { if (record != null) more(record); })); content.addView(actions);
        buildStatus(content); subtitleHint = label("正在读取资料…"); content.addView(subtitleHint);
        subtitlesBody = LabUi.column(this); content.addView(subtitlesBody); content.addView(label("已保存的解读")); answerBody = LabUi.column(this); content.addView(answerBody);
    }
    private void buildAi() {
        LinearLayout content = scrollColumn(body, true); recordTitle = LabUi.text(this, "", 16, LabUi.INK); recordTitle.setMaxLines(3); content.addView(recordTitle);
        buildScreenshotOption(content); buildStatus(content); subtitleHint = label("先生成字幕，再解读"); content.addView(subtitleHint);
        LinearLayout tools = LabUi.row(this);
        tools.addView(LabUi.icon(this, "article", "生成或重新生成所选模式解读", this::requestSummary));
        tools.addView(LabUi.icon(this, "captions", "查看保存的字幕", () -> { if (record != null) navigate("detail", record.id, false); }));
        tools.addView(LabUi.icon(this, "more", "资料操作", () -> { if (record != null) more(record); })); content.addView(tools);
        summaryHint = label(""); content.addView(summaryHint);
        answerBody = LabUi.column(this); content.addView(answerBody); content.addView(label("追问记录")); messagesBody = LabUi.column(this); content.addView(messagesBody);
        LinearLayout composer = LabUi.row(this); composer.setPadding(dp(16), dp(9), dp(12), dp(12)); composer.setBackgroundColor(LabUi.paper(this));
        question = LabUi.field(this, "围绕这段视频追问", true); question.setMaxLines(4); question.setFilters(new InputFilter[]{new InputFilter.LengthFilter(4000)});
        composer.addView(question, new LinearLayout.LayoutParams(0, -2, 1)); composer.addView(LabUi.icon(this, "send", "发送追问", () -> {
            if (record == null) return; EditText draft = question; String value = draft.getText().toString().trim(); if (value.isEmpty()) return;
            LabRecord selected = record.copy(); boolean selectedVisual = visual;
            Lab.confirmAi(this, selected, () -> { if (!selected.scope.equals(LabPlayback.scope())) return; if (LabJobs.busy(selected)) { LabUi.notice(this, "此视频正在处理，请稍后追问"); return; } LabJobs.ask(this, selected, value, selectedVisual); if (question == draft && value.equals(draft.getText().toString().trim())) draft.setText(""); paintStatus(); });
        })); body.addView(LabUi.line(this)); body.addView(composer);
    }
    private void buildScreenshotOption(LinearLayout content) {
        screenshotHint = label(screenshotDescription());
        screenshotToggle = toggle("附带视频截图", visual, checked -> {
            visual = checked; autoSummary = false; renderedAnswer = "";
            screenshotHint.setText(screenshotDescription()); paintRecord();
        });
        screenshotToggle.setEnabled(false);
        content.addView(screenshotToggle); content.addView(screenshotHint);
    }
    private String screenshotDescription() {
        return visual ? "下次生成或追问会附带最多 8 张视频截图，增加画面分析用量。切换开关不会发起请求。"
                : "只依据音频字幕解读，不抽取或发送视频截图。新视频默认关闭，生成和追问均使用此选项。";
    }
    private void generate() {
        if (!owns(record)) return;
        if (record.bilingualComplete()) { LabUi.notice(this, "已读取保存的字幕"); return; }
        LabRecord selected = record.copy(); runAi(() -> LabJobs.generate(this, selected));
    }
    private void summarize() {
        if (!owns(record)) return;
        if (!(visual ? record.visualSummary : record.summary).isEmpty()) { paintRecord(); return; }
        LabRecord selected = record.copy(); boolean selectedVisual = visual; runAi(() -> LabJobs.summarize(this, selected, selectedVisual));
    }
    private void requestSummary() {
        if (!owns(record)) return;
        if (LabJobs.busy(record)) { LabUi.notice(this, "此视频正在处理"); return; }
        if ((visual ? record.visualSummary : record.summary).isEmpty()) { summarize(); return; }
        final LabRecord selected = record.copy(); final boolean selectedVisual = visual;
        showRecordDialog(LabUi.dialog(this, "重新生成解读？")
            .setMessage("将使用当前模型" + (selectedVisual ? "并附带视频截图" : "，仅依据字幕") + "生成新版，产生 API 用量。成功后替换此模式的旧解读，失败时保留旧结果。")
            .setPositiveButton("重新生成", (d, w) -> {
                if (!owns(selected) || !selected.id.equals(recordId)) return;
                runAi(() -> LabJobs.summarize(this, selected, selectedVisual, true));
            }).setNegativeButton("取消", null));
    }
    private void runAi(Runnable action) {
        if (record == null) return; LabRecord selected = record.copy(); if (LabJobs.busy(selected)) { LabUi.notice(this, "此视频正在处理"); return; }
        Lab.confirmAi(this, selected, () -> { if (!selected.scope.equals(LabPlayback.scope())) return; action.run(); paintStatus(); });
    }
    private void buildStatus(LinearLayout parent) {
        LinearLayout row = LabUi.row(this); statusText = LabUi.text(this, "", 12, LabUi.MUTED); row.addView(statusText, new LinearLayout.LayoutParams(0, -2, 1));
        retryButton = LabUi.icon(this, "play", "继续或重试", () -> { if ("ai".equals(page)) requestSummary(); else generate(); }); row.addView(retryButton);
        cancelButton = LabUi.icon(this, "close", "取消当前任务", () -> { if (record != null) LabJobs.cancel(record); paintStatus(); }); row.addView(cancelButton); parent.addView(row);
        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal); progress.setMax(100); progress.setProgressTintList(ColorStateList.valueOf(LabUi.PINK)); progress.setProgressBackgroundTintList(ColorStateList.valueOf(LabUi.lineColor(this))); parent.addView(progress, new LinearLayout.LayoutParams(-1, dp(3)));
    }
    private void paintStatus() {
        if (record == null || statusText == null) return; boolean working = LabJobs.busy(record); String state = LabJobs.status(record);
        if(screenshotToggle!=null)screenshotToggle.setEnabled(!working);
        statusText.setText(working || !state.isEmpty() ? state : record.error); progress.setVisibility(working ? View.VISIBLE : View.GONE); progress.setProgress(Math.max(0, LabJobs.progress(record)));
        cancelButton.setVisibility(working ? View.VISIBLE : View.GONE); retryButton.setVisibility(!working && (!record.error.isEmpty() || !record.bilingualComplete()) ? View.VISIBLE : View.GONE);
    }
    private void loadRecord(boolean initial) {
        if (recordId.isEmpty() || !("detail".equals(page) || "ai".equals(page)) || !beginLoad()) return;
        final int ticket = generation; final String owner = scope, id = recordId; final Context app = getApplicationContext();
        if (!Lab.enqueue(() -> { try {
            LabRecord loaded = LabStore.get(app, owner, id); boolean saved = loaded != null && LabStore.offline(app, loaded); File file = saved ? LabStore.video(app, loaded) : null;
            Lab.MAIN.post(() -> { if (!active(ticket, owner) || !id.equals(recordId)) return;
                try {
                    if (!resumed) return;
                    if (loaded == null) {
                        LabUi.notice(this, "这条资料已删除或不可读取，已返回资料库");
                        backPages.clear(); backIds.clear(); page = "library"; recordId = ""; autoSummary = false; waitingForSubtitles = false; build(); return;
                    }
                    record = loaded; if ("detail".equals(page) && (!recordBuilt || (playerFile == null) != (file == null))) renderVideo(file);
                    recordBuilt = true; paintRecord();
                    if ("ai".equals(page) && autoSummary && resumed) {
                        if(LabJobs.busy(record)){
                            String kind=LabJobs.kind(record);
                            if("subtitles".equals(kind)||"download".equals(kind))waitingForSubtitles=true;
                            else autoSummary=false;
                        }else{
                            autoSummary=false;
                            if((!waitingForSubtitles||record.error.isEmpty())&&record.summary.isEmpty()&&record.visualSummary.isEmpty())summarize();
                            waitingForSubtitles=false;
                        }
                    }
                } finally { finishLoad(ticket, owner); }
            });
        } catch (Exception e) { Lab.MAIN.post(() -> {
            if (!active(ticket, owner)) return;
            try { LabUi.notice(this, "无法读取这条资料，请返回资料库后重试"); }
            finally { finishLoad(ticket, owner); }
        }); } })) {
            loading = false; reloadPending = false;
            LabUi.notice(this, "后台任务较多，请稍后重新打开这条资料");
        }
    }
    private void paintRecord() {
        if (record == null) return; paintStatus();
        subtitleHint.setText(record.bilingualComplete() ? "已读取保存的字幕 · " + record.cues.size() + " 段双语字幕" : record.cues.isEmpty() ? "先生成字幕，再解读" : "已保存 " + record.cues.size() + " 段字幕，继续时会复用已完成内容");
        if ("detail".equals(page)) {
            subtitlesBody.removeAllViews(); subtitlesBody.addView(LabUi.text(this, title(record), 18, LabUi.INK));
            if (!record.author.isEmpty()) subtitlesBody.addView(label("@" + record.author));
            if (record.cues.isEmpty()) subtitlesBody.addView(label("尚无字幕。点击字幕图标生成双语字幕。"));
            else for (LabCue cue : record.cues) {
                LinearLayout item = LabUi.column(this); item.setPadding(0, dp(9), 0, dp(9)); item.setBackground(LabUi.touch(this, 0, 6));
                item.addView(LabUi.text(this, LabUi.time(cue.startMs) + " – " + LabUi.time(cue.endMs), 11, LabUi.MUTED));
                item.addView(LabUi.text(this, cueText(cue), 14, LabUi.INK)); item.setOnClickListener(v -> seek(cue.startMs)); item.setFocusable(true); subtitlesBody.addView(item); subtitlesBody.addView(LabUi.line(this));
            }
            String combined = record.summary + (record.visualSummary.isEmpty() ? "" : "\n\n画面解读\n" + record.visualSummary); renderAnswer(combined.isEmpty() ? "尚无已保存的解读。" : combined);
        } else if ("ai".equals(page)) {
            if (recordTitle != null) recordTitle.setText(title(record));
            paintSummary();
            StringBuilder signature = new StringBuilder(); for (LabRecord.Message message : record.messages) signature.append(message.at).append(message.role).append(message.text);
            if (!signature.toString().equals(renderedMessages)) { renderedMessages = signature.toString(); messagesBody.removeAllViews(); for (LabRecord.Message message : record.messages) { TextView role = label("user".equals(message.role) ? "你" : "AI"); messagesBody.addView(role); messagesBody.addView(linked(message.text)); } }
        }
    }
    private void paintSummary() {
        boolean savedVisual = visual ? !record.visualSummary.isEmpty() : record.summary.isEmpty() && !record.visualSummary.isEmpty();
        String answer = savedVisual ? record.visualSummary : record.summary;
        summaryHint.setText(answer.isEmpty() ? "" : "已读取保存的" + (savedVisual ? "画面解读" : "字幕解读")
            + (savedVisual != visual ? " · 所选模式尚无结果，点击解读图标生成" : " · 点击解读图标可重新生成"));
        renderAnswer(answer.isEmpty() ? LabJobs.busy(record) ? "正在处理。完成的字幕和解读会自动保存在这条资料中。" : "点击解读图标生成内容。" : answer);
    }
    private void renderAnswer(String value) { if (value.equals(renderedAnswer)) return; renderedAnswer = value; answerBody.removeAllViews(); answerBody.addView(linked(value)); }
    private TextView linked(String value) {
        TextView text = LabUi.text(this, value, 15, LabUi.INK); text.setPadding(0, dp(7), 0, dp(12)); text.setTextIsSelectable(true);
        SpannableString spans = new SpannableString(value); Matcher matcher = Pattern.compile("\\[?(\\d{1,3}):(\\d{2})(?:\\])?").matcher(value);
        while (matcher.find()) { long seconds = Long.parseLong(matcher.group(1)) * 60 + Long.parseLong(matcher.group(2)); if (Integer.parseInt(matcher.group(2)) >= 60) continue; final long position = seconds * 1000; spans.setSpan(new ClickableSpan() { public void onClick(View widget) { seek(position); } public void updateDrawState(android.text.TextPaint paint) { paint.setColor(LabUi.PINK); paint.setUnderlineText(false); } }, matcher.start(), matcher.end(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE); }
        text.setText(spans); text.setMovementMethod(LinkMovementMethod.getInstance()); text.setHighlightColor(0x22FE2C55); return text;
    }
    private String cueText(LabCue cue) { return cue.translation.isEmpty() ? cue.text : cue.text.isEmpty() ? cue.translation : cue.translation + "\n" + cue.text; }
    private void renderVideo(File file) {
        releasePlayer(); videoBody.removeAllViews(); playerFile = file;
        if (file == null) {
            videoBody.addView(LabUi.text(this, "视频尚未离线保存", 16, LabUi.INK)); videoBody.addView(label("字幕和解读始终可在这里查看。"));
            LinearLayout row = LabUi.row(this); row.addView(LabUi.icon(this, "link", "打开原视频", () -> original(record))); row.addView(LabUi.icon(this, "download", "保存离线视频", () -> download(record))); videoBody.addView(row); return;
        }
        FrameLayout frame = new FrameLayout(this); frame.setBackgroundColor(0xFF111111); videoBody.addView(frame, new LinearLayout.LayoutParams(-1, dp(245)));
        player = new VideoView(this); FrameLayout.LayoutParams videoLp = new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER); frame.addView(player, videoLp);
        MediaController controller = new MediaController(this); controller.setAnchorView(player); player.setMediaController(controller);
        player.setOnPreparedListener(media -> { media.setLooping(false); if (savedPosition > 0) player.seekTo(savedPosition); if (resumed) { Lab.MAIN.removeCallbacks(ticker); Lab.MAIN.post(ticker); } });
        player.setOnErrorListener((media, what, extra) -> { LabUi.notice(this, "本地视频暂时无法播放，可打开原视频或重新下载"); return true; }); player.setVideoPath(file.getPath());
        currentCaption = LabUi.text(this, "", 15, LabUi.INK); currentCaption.setGravity(Gravity.CENTER); currentCaption.setPadding(dp(8), dp(10), dp(8), dp(10)); videoBody.addView(currentCaption);
        videoBody.addView(label("点击播放；点字幕时间可跳转。")); if (resumed) Lab.MAIN.post(ticker);
    }
    private void releasePlayer() {
        Lab.MAIN.removeCallbacks(ticker); if (player != null) { try { player.stopPlayback(); } catch (RuntimeException ignored) { } player.setOnPreparedListener(null); player.setOnErrorListener(null); }
        player = null; currentCaption = null; playerFile = null;
    }
    private void seek(long position) {
        if (record == null || !record.scope.equals(LabPlayback.scope())) return;
        if (player != null) { player.seekTo((int)Math.max(0, Math.min(Integer.MAX_VALUE, position))); player.start(); return; }
        if (LabPlayback.seek(record.id, position)) { Lab.openTikTok(this); return; }
        if (!"detail".equals(page)) { navigate("detail", record.id, false); savedPosition = (int)Math.min(Integer.MAX_VALUE, Math.max(0, position)); }
        else LabUi.notice(this, "请先保存离线视频，或在 TikTok 中打开同一视频");
    }

    private void more(LabRecord selected) {
        if(!owns(selected))return;
        final LabRecord snapshot = selected.copy();
        String[] actions = {"编辑标签", "保存离线视频", "打开原视频", "导出双语 SRT", "移除离线视频", "删除资料"};
        showRecordDialog(LabUi.dialog(this, title(snapshot)).setItems(actions, (d, which) -> {
            if(!owns(snapshot))return;
            if (which == 0) editTags(snapshot);
            else if (which == 1) download(snapshot);
            else if (which == 2) original(snapshot);
            else if (which == 3) export(snapshot);
            else if (which == 4) remove(snapshot, false);
            else remove(snapshot, true);
        }).setNegativeButton("取消", null));
    }
    private void editTags(LabRecord selected) {
        if(!owns(selected))return;
        final String owner = scope; final Context app = getApplicationContext();
        Lab.io(() -> { try {
            LinkedHashSet<String> known = new LinkedHashSet<>(selected.tags); for (LabRecord item : LabStore.list(app, owner)) known.addAll(item.tags);
            List<String> names = new ArrayList<>(known); Collections.sort(names); Lab.MAIN.post(() -> {
                if (!scope.equals(owner) || !owns(selected)) return;
                boolean[] choices = new boolean[names.size()]; for (int i = 0; i < choices.length; i++) choices[i] = selected.tags.contains(names.get(i));
                LinearLayout content = LabUi.column(this); content.setPadding(dp(20), dp(12), dp(20), dp(8)); EditText fresh = LabUi.field(this, "新标签，用逗号分隔", false); fresh.setFilters(new InputFilter[]{new InputFilter.LengthFilter(1000)}); content.addView(fresh);
                showRecordDialog(LabUi.dialog(this, "编辑标签").setMultiChoiceItems(names.toArray(new String[0]), choices, (d, index, checked) -> choices[index] = checked).setView(content)
                    .setPositiveButton("保存", (d, w) -> {
                        if(!owns(selected))return;
                        LinkedHashSet<String> tags = new LinkedHashSet<>(); for (int i = 0; i < choices.length; i++) if (choices[i]) tags.add(names.get(i));
                        for (String value : fresh.getText().toString().split("[,，\\n]")) { String clean = value.trim(); if (!clean.isEmpty()) tags.add(clean.length() > 40 ? clean.substring(0, 40) : clean); if (tags.size() >= 30) break; }
                        List<String> saved = new ArrayList<>(tags); if (saved.size() > 30) saved = new ArrayList<>(saved.subList(0, 30)); final List<String> finalTags = saved; edit(selected, r -> r.tags = new ArrayList<>(finalTags), "已保存标签");
                    }).setNegativeButton("取消", null));
            });
        } catch (Exception e) { fail("无法读取标签，请稍后重试"); } });
    }
    private void original(LabRecord selected) {
        if (!owns(selected)) return;
        try {
            Uri uri = Uri.parse(selected.shareUrl); if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null || !(uri.getHost().equalsIgnoreCase("tiktok.com") || uri.getHost().toLowerCase(Locale.ROOT).endsWith(".tiktok.com"))) { LabUi.notice(this, "原视频链接不可用，请在 TikTok 中找到这段视频"); return; }
            startActivity(new Intent(Intent.ACTION_VIEW, uri).setPackage(getPackageName()));
        } catch (Exception e) { LabUi.notice(this, "无法打开原视频，请在 TikTok 中找到这段视频"); }
    }
    private void remove(LabRecord selected, boolean everything) {
        if(!owns(selected))return;
        if (LabJobs.busy(selected)) { LabUi.notice(this, "请先取消此视频任务，等待停止后再删除"); return; }
        showRecordDialog(LabUi.dialog(this, everything ? "删除这条资料？" : "移除离线视频？").setMessage(everything ? "会删除此账号下的字幕、解读、标签、追问和离线视频。" : "字幕、解读、收藏和标签会保留。")
            .setPositiveButton(everything ? "删除" : "移除", (d, w) -> {
                if(!owns(selected))return;
                if (LabJobs.busy(selected)) { LabUi.notice(this, "任务正在运行，暂时无法删除"); return; }
                Context app = getApplicationContext(); if (!Lab.enqueue(() -> {
                    try {
                        synchronized (LabJobs.class) {
                            if (!selected.scope.equals(LabPlayback.scope())) return;
                            if (LabJobs.busy(selected)) { fail("任务正在运行，暂时无法删除"); return; }
                            if (everything) LabStore.delete(app, selected.scope, selected.id); else LabStore.removeVideo(app, selected);
                        }
                        Lab.MAIN.post(() -> { if (!owns(selected)) return; if (everything && recordId.equals(selected.id)) navigate("library", "", false); else reload(); });
                    } catch (Exception e) { fail("删除失败，请检查存储空间后重试"); }
                })) LabUi.notice(this, "后台任务较多，请稍后重试");
            }).setNegativeButton("取消", null));
    }
    private void export(LabRecord selected) {
        if(!owns(selected))return;
        if (!selected.hasSubtitles()) { LabUi.notice(this, "请先生成字幕"); return; }
        pendingExportScope = selected.scope; pendingExportId = selected.id; String name = selected.id.replaceAll("[^a-zA-Z0-9_-]", "_"); if (name.length() > 80) name = name.substring(0, 80);
        try { startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/x-subrip").putExtra(Intent.EXTRA_TITLE, "Mi-" + name + ".srt"), EXPORT_SRT); }
        catch (Exception e) { pendingExportScope = ""; pendingExportId = ""; LabUi.notice(this, "系统文件保存界面不可用"); }
    }
    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data); if (requestCode != EXPORT_SRT) return;
        String owner = pendingExportScope, id = pendingExportId; pendingExportScope = ""; pendingExportId = ""; Uri uri = data == null ? null : data.getData();
        if (resultCode != RESULT_OK || id.isEmpty() || uri == null || !"content".equals(uri.getScheme()) || !scope.equals(owner) || !scope.equals(LabPlayback.scope())) return;
        Context app = getApplicationContext(); Lab.io(() -> { try {
            if (!owner.equals(LabPlayback.scope())) return;
            LabRecord selected = LabStore.get(app, owner, id);
            if (selected == null || !selected.hasSubtitles()) throw new IllegalStateException();
            StringBuilder srt = new StringBuilder(); int index = 1; for (LabCue cue : selected.cues) { if (cue.endMs <= cue.startMs) continue; srt.append(index++).append('\n').append(srtTime(cue.startMs)).append(" --> ").append(srtTime(cue.endMs)).append('\n').append(cueText(cue)).append("\n\n"); }
            try (OutputStream out = app.getContentResolver().openOutputStream(uri, "wt")) { if (out == null) throw new IllegalStateException(); out.write(srt.toString().getBytes(StandardCharsets.UTF_8)); }
            Lab.MAIN.post(() -> { if (!isFinishing()) LabUi.notice(this, "已导出双语 SRT"); });
        } catch (Exception e) { fail("字幕导出失败，请重新选择保存位置"); } });
    }
    static String srtTime(long ms) { long value = Math.max(0, ms); return String.format(Locale.ROOT, "%02d:%02d:%02d,%03d", value / 3600000, value / 60000 % 60, value / 1000 % 60, value % 1000); }

    private void buildSettings() {
        LinearLayout content = scrollColumn(body, false); SharedPreferences prefs = LabConfig.prefs(this);
        content.addView(LabUi.text(this, "浮球与字幕", 17, LabUi.INK));
        content.addView(toggle("启用 Mi 实验室", LabConfig.enabled(this), checked -> { LabConfig.setEnabled(this, checked); Lab.refresh(this); }));
        content.addView(toggle("显示浮球", prefs.getBoolean("bubble_visible", true), checked -> { prefs.edit().putBoolean("bubble_visible", checked).apply(); Lab.refresh(this); }));
        content.addView(LabUi.item(this, "palette", "菜单外观", "大小、颜色、透明度与背景效果", false, () -> navigate("appearance", "", false)));
        content.addView(toggle("自动显示已有字幕", prefs.getBoolean("auto_captions", true), checked -> prefs.edit().putBoolean("auto_captions", checked).apply()));
        content.addView(LabUi.item(this, "language", "字幕语言", "中文 / 原文", false, () -> {
            int current = prefs.getInt("subtitle_mode", 3); boolean[] selected = {(current & 1) != 0, (current & 2) != 0};
            android.app.AlertDialog dialog=LabUi.dialog(this, "字幕语言").setMultiChoiceItems(new String[]{"中文", "原文"}, selected, (d, i, checked) -> selected[i] = checked).setPositiveButton("保存", null).setNegativeButton("取消", null).create();
            dialog.setOnShowListener(d->dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
                if(!selected[0]&&!selected[1]){LabUi.notice(this,"请至少保留一种字幕语言");return;}
                prefs.edit().putInt("subtitle_mode",(selected[0]?1:0)|(selected[1]?2:0)).apply();Lab.refresh(this);dialog.dismiss();
            }));dialog.show();
        }));
        content.addView(LabUi.item(this, "text_fields", "字幕字号", prefs.getInt("subtitle_font", 18) + " sp", false, () -> slider("字幕字号", "subtitle_font", 12, 30, 18, " sp")));
        content.addView(LabUi.item(this, "palette", "字幕窗不透明度", prefs.getInt("subtitle_opacity", 85) + "%", false, () -> slider("字幕窗不透明度", "subtitle_opacity", 35, 100, 85, "%")));
        content.addView(LabUi.line(this)); content.addView(label("OpenAI 官方 API"));
        TextView keyStatus = LabUi.text(this, "正在检查密钥…", 12, LabUi.MUTED); content.addView(keyStatus);
        keyField = LabUi.field(this, "填写新 API Key；留空保留现有密钥", false); keyField.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        keyField.setSaveEnabled(false); keyField.setSaveFromParentEnabled(false); keyField.setFreezesText(false); keyField.setFilters(new InputFilter[]{new InputFilter.LengthFilter(16000)});
        if (Build.VERSION.SDK_INT >= 26) { keyField.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS); keyField.setImeOptions(EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING); }
        content.addView(keyField);
        final EditText input = keyField;
        LabModelPicker model = new LabModelPicker(this, LabConfig.model(this));
        LinearLayout actions = LabUi.row(this); content.addView(actions);
        android.widget.Button save = new android.widget.Button(this);
        save.setText("保存密钥与配置"); save.setTextColor(LabUi.ink(this));
        save.setContentDescription("加密保存 API Key 与模型配置");
        if (Build.VERSION.SDK_INT >= 26) save.setTooltipText("加密保存 API Key 与模型配置");
        ImageButton remove = LabUi.icon(this, "close", "删除保存的 API Key", () -> { });
        actions.addView(save, new LinearLayout.LayoutParams(0, -2, 1)); actions.addView(remove);
        save.setOnClickListener(v -> saveApiSettings(input, model, keyStatus, save, remove, false));
        final int settingsTicket = generation; final String settingsOwner = scope;
        remove.setOnClickListener(v -> LabUi.dialog(this, "删除 API Key？")
            .setMessage("字幕和资料会保留；之后使用 AI 需要重新填写密钥。")
            .setPositiveButton("删除", (d, w) -> {
                if (active(settingsTicket, settingsOwner) && "settings".equals(page))
                    saveApiSettings(input, model, keyStatus, save, remove, true);
            }).setNegativeButton("取消", null).show());
        content.addView(LabUi.text(this, "密钥加密保存在本机，不参与系统备份。留空保存会保留已有密钥。", 12, LabUi.MUTED));
        content.addView(label("用于字幕翻译、视频解读和追问")); content.addView(model.view());
        content.addView(label("字幕转写"));
        LinearLayout engineRow=LabUi.row(this);
        TextView engineName=LabUi.text(this,transcriberName(),14,LabUi.INK);
        engineRow.addView(LabUi.icon(this,"mic","选择字幕转写模型",()->chooseTranscriber(engineName)));
        engineRow.addView(engineName,new LinearLayout.LayoutParams(0,-2,1));
        engineRow.addView(LabUi.icon(this,"info","字幕模型说明",()->LabUi.dialog(this,"字幕转写模型")
                .setMessage("Whisper 使用语音服务返回的字幕时间戳，是默认选项。\n\nGPT Transcribe 为实验性备选，按约 10 秒片段显示，时间精度较低。\n\n切换只影响新制作的字幕；已有字幕继续复用，未完成任务沿用原模型。\n\nOpenAI 已公告 Whisper 于 2027 年 2 月 26 日停用。")
                .setPositiveButton("知道了",null).show()));
        engineRow.setOnClickListener(v->chooseTranscriber(engineName));content.addView(engineRow);
        content.addView(LabUi.text(this, "生成时会将所需音频、字幕与所选画面发送到 OpenAI 官方 API，并按你的账户计费。解读和追问会先生成或复用同一份双语字幕。显示已有字幕不产生请求。", 12, LabUi.MUTED));
        content.addView(label("资料与离线视频")); storageText = LabUi.text(this, "正在计算当前账号占用…", 12, LabUi.MUTED); content.addView(storageText);
        content.addView(label("可在每条资料的操作菜单中导出字幕、移除视频或删除资料。"));
        content.addView(LabUi.item(this,"storage","清理临时缓存",null,false,this::clearTemporary));
        final int ticket = generation, revision = keyRevision; final String owner = scope; final Context app = getApplicationContext();
        Lab.io(() -> {
            String state; try { state = LabConfig.key(app).isEmpty() ? "尚未保存 API Key" : "已安全保存 API Key"; } catch (Exception e) { state = "已保存密钥不可用，请重新保存或删除"; }
            String keyState = state; long bytes = 0; try { bytes = LabStore.bytes(app, owner); } catch (Exception ignored) { }
            final long used = bytes; Lab.MAIN.post(() -> { if (active(ticket, owner) && "settings".equals(page)) { if (revision == keyRevision) keyStatus.setText(keyState); storageText.setText(String.format(Locale.ROOT, "当前账号约 %.1f MB", used / 1048576.0)); } });
        });
    }
    private void saveApiSettings(EditText input, LabModelPicker model, TextView keyStatus, View save, View remove, boolean deleting) {
        if (!save.isEnabled()) return;
        String chosen = model.selectedModel();
        if (!deleting && !LabModels.validModelId(chosen)) {
            LabUi.notice(this, "请选择预设模型，或填写有效的自定义模型 ID"); return;
        }
        final String secret = deleting ? "" : input.getText().toString().trim();
        final Context app = getApplicationContext(); final String owner = scope; final int ticket = generation;
        keyRevision++; save.setEnabled(false); remove.setEnabled(false); input.setEnabled(false);
        keyStatus.setText(deleting ? "正在删除密钥…" : "正在加密保存…");
        boolean queued = Lab.enqueue(() -> {
            String result; boolean succeeded = false;
            try {
                if (!owner.equals(LabPlayback.scope())) throw new IllegalStateException();
                if (deleting || !secret.isEmpty()) LabConfig.saveKey(app, secret);
                boolean configured = !deleting && !LabConfig.key(app).isEmpty();
                if (!deleting && !LabConfig.prefs(app).edit().putString("model", chosen).commit())
                    throw new LabConfig.KeyStorageException(configured ? "密钥已加密保存，但模型配置保存失败，请重试" : "模型配置保存失败，请检查存储空间后重试");
                result = deleting ? "已删除 API Key" : configured ? "API Key 已加密保存，配置已保存" : "模型配置已保存；尚未填写 API Key，暂时无法使用 AI";
                succeeded = true;
            } catch (LabConfig.KeyStorageException e) { result = e.getMessage(); }
            catch (Exception e) { result = "未能完成操作，请重试"; }
            final String message = result; final boolean saved = succeeded;
            Lab.MAIN.post(() -> {
                if (!active(ticket, owner) || !"settings".equals(page)) return;
                save.setEnabled(true); remove.setEnabled(true); input.setEnabled(true);
                if (saved) input.setText("");
                keyStatus.setText(message); LabUi.notice(this, message);
            });
        });
        if (!queued) {
            save.setEnabled(true); remove.setEnabled(true); input.setEnabled(true);
            keyStatus.setText("后台任务较多，请稍后重试；本次操作未执行");
        }
    }
    private interface Checked { void accept(boolean checked); }
    private void clearTemporary(){
        if(Lab.anyBusy()){LabUi.notice(this,"请等待任务结束或取消后再清理");return;}
        LabUi.dialog(this,"清理临时缓存？").setMessage("已下载的视频、字幕和解读会保留。未完成任务的临时音频会清除，继续时可能需要重新下载视频。")
                .setPositiveButton("清理",(d,w)->{
                    Context app=getApplicationContext();
                    Lab.io(()->{try{
                        synchronized(LabJobs.class){if(Lab.anyBusy()){fail("仍有任务在处理，请稍后清理");return;}LabStore.clearWork(app);}
                        Lab.MAIN.post(()->{if(!isFinishing())LabUi.notice(this,"已清理临时缓存");});
                    }catch(Exception e){fail("无法清理缓存，请稍后重试");}});
                }).setNegativeButton("取消",null).show();
    }
    private String transcriberName(){return "gpt-transcribe".equals(LabConfig.transcriber(this))?"GPT Transcribe · 实验性":"Whisper · 默认";}
    private void chooseTranscriber(TextView display){
        String[] models={"whisper-1","gpt-transcribe"};
        int[] choice={"gpt-transcribe".equals(LabConfig.transcriber(this))?1:0};
        LabUi.dialog(this,"字幕转写模型").setSingleChoiceItems(new String[]{"Whisper（默认）","GPT Transcribe（实验性）"},choice[0],(d,index)->choice[0]=index)
                .setPositiveButton("保存",(d,w)->{LabConfig.setTranscriber(this,models[choice[0]]);display.setText(transcriberName());})
                .setNegativeButton("取消",null).show();
    }
    private CheckBox toggle(String label, boolean checked, Checked changed) {
        CheckBox box = new CheckBox(this); box.setText(label); box.setTextColor(LabUi.ink(this)); box.setTextSize(14); box.setPadding(0, dp(8), 0, dp(8));
        box.setButtonTintList(new ColorStateList(new int[][]{new int[]{android.R.attr.state_checked},new int[]{}},new int[]{LabUi.PINK,LabUi.muted(this)})); box.setChecked(checked); box.setOnCheckedChangeListener((button, value) -> changed.accept(value)); return box;
    }
    private void slider(String title, String key, int min, int max, int fallback, String unit) {
        LinearLayout content = LabUi.column(this); content.setPadding(dp(24), dp(12), dp(24), dp(8)); TextView value = label(""); content.addView(value);
        SeekBar slider = new SeekBar(this); slider.setMax(max - min); slider.setProgress(Math.max(0, Math.min(max - min, LabConfig.prefs(this).getInt(key, fallback) - min))); value.setText((slider.getProgress() + min) + unit);
        slider.setProgressTintList(ColorStateList.valueOf(LabUi.ink(this))); slider.setThumbTintList(ColorStateList.valueOf(LabUi.PINK)); slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() { public void onProgressChanged(SeekBar bar,int progress,boolean user){value.setText((progress+min)+unit);}public void onStartTrackingTouch(SeekBar bar){}public void onStopTrackingTouch(SeekBar bar){} }); content.addView(slider);
        LabUi.dialog(this, title).setView(content).setPositiveButton("保存", (d,w) -> { LabConfig.prefs(this).edit().putInt(key, slider.getProgress() + min).apply(); Lab.refresh(this); build(); }).setNegativeButton("取消", null).show();
    }
    private void fail(String message) { Lab.MAIN.post(() -> { if (!isFinishing() && !isDestroyed()) LabUi.notice(this, message); }); }
    private static String title(LabRecord record) { return record.title.isEmpty() ? "视频 " + record.id : record.title; }
    private static String join(List<String> values, String separator) { StringBuilder b = new StringBuilder(); for (String value : values) { if (b.length() > 0) b.append(separator); b.append(value); } return b.toString(); }
}
