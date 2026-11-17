package mi.tiktokmi;

import android.app.Activity;
import android.app.Fragment;
import android.view.LayoutInflater;
import android.view.ViewGroup;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputFilter;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import java.io.File;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** A self-contained, account-scoped home for saved laboratory material. */
public final class LabPage extends Fragment {
    private Activity activity;
    private FrameLayout container;
    private boolean closed;
    private int originalInputMode;
    private static final int EXPORT_SRT = 6213;
    private String scope = "", page = "library", recordId = "", query = "", filter = "all", tag = "";
    private boolean visual, resumed, autoSummary, recordBuilt, waitingForSubtitles, startAfterSeek;
    private boolean loading, reloadPending;
    private boolean managing, deleting;
    private long managementOperation;
    private final Set<String> selectedRecords = new LinkedHashSet<>();
    private TextView selectionCount;
    private int generation, savedPosition;
    private LinearLayout shell, body, cards, tagsRow, answerBody, messagesBody, subtitlesBody, videoBody;
    private TextView statusText, subtitleHint, storageText, recordTitle;
    private TextView summaryHint, recordMeta;
    private String detailTab = "subtitles";
    private boolean descriptionExpanded;
    private LinearLayout detailActions, detailComposer, summaryControls;
    private final List<TextView> detailTabs = new ArrayList<>();
    private String pendingExportMode = "raw";
    private ProgressBar progress;
    private ImageButton cancelButton, retryButton;
    private EditText question;
    private LabApiSettings apiEditor;
    private LabAiSettings aiEditor;
    private LabLibraryView libraryView;
    private LabTasks tasksView;
    private LabTranscript transcript;
    private Bundle transcriptState;
    private List<LabRecord> visibleRecords = new ArrayList<>();
    private List<LabRecord> warmedRecords;
    private String libraryAnchor = "";
    private int libraryTop;
    private File playerFile;
    private LabRecord record, displayedRecord;
    private List<LabCue> displayedCues = Collections.emptyList();
    private boolean displayedSentence;
    private String pendingExportScope = "", pendingExportId = "";
    private android.app.AlertDialog recordDialog;
    private List<LabRecord> records = new ArrayList<>();
    private Set<String> offline = new LinkedHashSet<>();
    private String renderedAnswer = "", renderedMessages = "";
    private final ArrayList<String> backPages = new ArrayList<>(), backIds = new ArrayList<>();
    private final Runnable listener = () -> {
        if (!resumed) return;
        if (!scope.equals(LabPlayback.scope())) { resetAccount(); return; }
        if (browsing()) loadLibrary();
        else if ("tasks".equals(page) && tasksView != null) tasksView.render();
        else if ("detail".equals(page) || "ai".equals(page)) { paintStatus(); loadRecord(false); }
    };
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        activity = getActivity();
        originalInputMode = activity.getWindow().getAttributes().softInputMode;
        scope = LabPlayback.scope();
        if (state != null && scope.equals(state.getString("lab_scope", ""))) {
            page = safePage(state.getString("lab_page", "library")); recordId = state.getString("lab_id", "");
            visual = state.getBoolean("lab_visual", false); query = state.getString("lab_query", "");
            filter = state.getString("lab_filter", "all"); tag = state.getString("lab_tag", "");
            if ("history".equals(filter) || "history".equals(state.getString("lab_page", ""))) filter = "all";
            managing = state.getBoolean("lab_managing", false);
            ArrayList<String> selected = state.getStringArrayList("lab_selected"); if (selected != null) selectedRecords.addAll(selected);
            libraryAnchor = state.getString("lab_library_anchor", ""); libraryTop = state.getInt("lab_library_top", 0);
            savedPosition = state.getInt("lab_position", 0); startAfterSeek = state.getBoolean("lab_seek_start", false);
            detailTab = state.getString("lab_detail_tab", "subtitles"); descriptionExpanded = state.getBoolean("lab_description_expanded", false);
            transcriptState = state;
            ArrayList<String> pages=state.getStringArrayList("lab_back_pages"),ids=state.getStringArrayList("lab_back_ids");
            if(pages!=null&&ids!=null&&pages.size()==ids.size())for(int i=Math.max(0,pages.size()-32);i<pages.size();i++){
                backPages.add(safePage(pages.get(i)));backIds.add(safeId(ids.get(i)));
            }
        } else acceptIntent(LabPanels.intent(getArguments()));
        restoreExportState(state);
    }
    @Override public View onCreateView(LayoutInflater inflater, ViewGroup parent, Bundle state) {
        container = new FrameLayout(activity);
        container.setClickable(true);
        build();
        return container;
    }
    void open(Intent intent) {
        if (!Lab.internalNavigation(intent)) return;
        String owner = intent.getStringExtra("scope");
        if (owner != null && !scope.equals(owner)) return;
        navigate(intent.getStringExtra("page"), safeId(intent.getStringExtra("video_id")), "ai".equals(intent.getStringExtra("page")));
    }
    void closing() { closed = true; generation++; if (transcript != null) transcript.stop(); }
    String location() { return scope + ":" + page + ":" + recordId; }


    private void acceptIntent(Intent intent) {
        backPages.clear();backIds.clear();
        if(!Lab.internalNavigation(intent))intent=null;
        String owner = intent == null ? null : intent.getStringExtra("scope");
        String requested = intent == null ? "library" : safePage(intent.getStringExtra("page"));
        boolean validOwner = owner == null || scope.equals(owner);
        page = validOwner ? requested : "library";
        if (validOwner && intent != null && "history".equals(intent.getStringExtra("page"))) filter = "all";
        if (validOwner && intent != null && "offline".equals(intent.getStringExtra("page"))) { filter = "offline"; query = ""; tag = ""; }
        recordId = validOwner && intent != null ? safeId(intent.getStringExtra("video_id")) : "";
        if (("ai".equals(page) || "detail".equals(page) || "watch".equals(page)) && recordId.isEmpty()) page = "library";
        detailTab = "subtitles"; descriptionExpanded = false; visual = false; autoSummary = "ai".equals(page); waitingForSubtitles=false; savedPosition = 0; startAfterSeek = false;
    }
    private static String safePage(String value) { return java.util.Arrays.asList("settings", "appearance", "menu_appearance", "menu_tools", "api", "api_edit", "models", "prompts", "subtitles", "storage", "tasks", "ai", "detail").contains(value) ? value : "library"; }
    private static String safeId(String value) { return value == null || value.length() > 512 ? "" : value; }
    @Override public void onResume() {
        activity.getWindow().setSoftInputMode((originalInputMode & ~WindowManager.LayoutParams.SOFT_INPUT_MASK_ADJUST)
                | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        super.onResume(); resumed = true; LabJobs.addListener(listener); LabPanels.changed(activity);
        if (!scope.equals(LabPlayback.scope())) { resetAccount(); return; }
        if (browsing()) loadLibrary();
        else if ("tasks".equals(page) && tasksView != null) tasksView.render();
        else if ("detail".equals(page) || "ai".equals(page)) loadRecord(false);
        if (transcript != null) transcript.start();
    }
    @Override public void onPause() {
        LabSummaryWindow.dismiss(activity);
        if ("menu_appearance".equals(page)) LabMenuSettings.savePending(body);
        resumed = false; LabJobs.removeListener(listener);
        if (transcript != null) transcript.stop();
        dismissRecordDialog();
        activity.getWindow().setSoftInputMode(originalInputMode);
        super.onPause();
    }
    @Override public void onStop() {
        if (apiEditor != null) apiEditor.clearSecret();
        super.onStop();
    }
    @Override public void onDestroy() {
        if (transcript != null) transcript.stop();
        if (aiEditor != null) aiEditor.dismiss(); if (apiEditor != null) apiEditor.dismiss();
        closed = true; generation++; dismissRecordDialog(); releasePlayer(); LabJobs.removeListener(listener); super.onDestroy();
    }
    @Override public void onDestroyView() {
        generation++; dismissRecordDialog();
        if (transcript != null) { transcript.stop(); transcript = null; }
        if (apiEditor != null) apiEditor.dismiss();
        if (aiEditor != null) aiEditor.dismiss();
        container = null;
        super.onDestroyView();
    }
    @Override public void onSaveInstanceState(Bundle out) {
        out.putString("lab_scope", scope); out.putString("lab_page", page); out.putString("lab_id", recordId);
        out.putBoolean("lab_visual", visual); out.putString("lab_query", query); out.putInt("lab_position", savedPosition); out.putBoolean("lab_seek_start", startAfterSeek);
        out.putStringArrayList("lab_back_pages",backPages);out.putStringArrayList("lab_back_ids",backIds);
        out.putString("lab_detail_tab", detailTab); out.putBoolean("lab_description_expanded", descriptionExpanded);
        if (transcript != null) transcript.save(out);
        if (libraryView != null) { libraryAnchor = libraryView.anchorId(); libraryTop = libraryView.anchorTop(); }
        out.putBoolean("lab_managing", managing); out.putStringArrayList("lab_selected", new ArrayList<>(selectedRecords));
        out.putString("lab_filter", filter); out.putString("lab_tag", tag);
        out.putString("lab_library_anchor", libraryAnchor); out.putInt("lab_library_top", libraryTop);
        saveExportState(out);
        super.onSaveInstanceState(out);
    }
    private void saveExportState(Bundle out) {
        out.putString("lab_export_scope", pendingExportScope); out.putString("lab_export_id", pendingExportId); out.putString("lab_export_mode", pendingExportMode);
    }
    private void restoreExportState(Bundle state) {
        pendingExportScope = ""; pendingExportId = ""; pendingExportMode = "raw";
        if (state == null || !scope.equals(state.getString("lab_export_scope", ""))) return;
        String id = safeId(state.getString("lab_export_id", ""));
        if (!id.isEmpty()) { pendingExportScope = scope; pendingExportId = id; pendingExportMode = "sentence".equals(state.getString("lab_export_mode", "raw")) ? "sentence" : "raw"; }
    }
    public void onBackPressed() {
        if (apiEditor != null && apiEditor.confirmLeave(this::performBack)) return;
        if (aiEditor != null && aiEditor.confirmLeave(this::performBack)) return;
        performBack();
    }
    private void performBack() {
        if (browsing() && managing) { if (!deleting) { managing = false; selectedRecords.clear(); build(); } else LabUi.notice(activity, "正在删除资料，请稍候"); return; }
        if(backPages.isEmpty()){LabPanels.close(activity);return;}
        int last=backPages.size()-1;page=backPages.remove(last);String previousId=backIds.remove(last);
        if(!recordId.equals(previousId))visual=false;
        recordId=previousId;
        autoSummary=false;waitingForSubtitles=false;savedPosition=0;startAfterSeek=false;build();
    }
    private void resetAccount() {
        managementOperation++; managing = false; deleting = false; selectedRecords.clear();
        scope = LabPlayback.scope(); query = ""; tag = ""; filter = "all"; records.clear(); offline.clear(); pendingExportScope = ""; pendingExportId = "";
        warmedRecords = null; visibleRecords.clear(); libraryAnchor=""; libraryTop=0;
        visual=false; detailTab="subtitles"; descriptionExpanded=false;
        libraryView = null; backPages.clear();backIds.clear();page="library";recordId="";autoSummary=false;waitingForSubtitles=false;savedPosition=0;startAfterSeek=false;build();
    }
    void accountChanged(){LabSummaryWindow.accountChanged();if(!scope.equals(LabPlayback.scope()))resetAccount();}
    private void navigate(String next, String id, boolean summarize) {
        if ("history".equals(next)) filter = "all";
        if ("offline".equals(next)) { filter = "offline"; query = ""; tag = ""; libraryAnchor = ""; libraryTop = 0; libraryView = null; }
        if(!page.equals(safePage(next))||!recordId.equals(id==null?"":id)){
            if(backPages.size()>=32){backPages.remove(0);backIds.remove(0);}
            backPages.add(page);backIds.add(recordId);
        }
        if (question != null) question.setText("");
        if(!recordId.equals(id==null?"":id))visual=false;
        if (!page.equals(safePage(next)) || !recordId.equals(id == null ? "" : id)) { detailTab = "subtitles"; descriptionExpanded = false; }
        page = safePage(next); recordId = id == null ? "" : id; autoSummary = summarize; waitingForSubtitles=false;
        savedPosition = 0; startAfterSeek = false; build();
    }
    private boolean isFinishing() { return closed || activity == null || activity.isFinishing(); }
    private boolean isDestroyed() { return closed || activity == null || activity.isDestroyed(); }
    private Context getApplicationContext() { return activity.getApplicationContext(); }
    private String getPackageName() { return activity.getPackageName(); }
    private boolean active(int ticket, String owner) { return ticket == generation && owner.equals(scope) && owner.equals(LabPlayback.scope()) && !isFinishing() && !isDestroyed(); }
    private void build() {
        tasksView = null;
        if (transcript != null) { transcript.stop(); transcript = null; }
        if (libraryView != null) { libraryAnchor = libraryView.anchorId(); libraryTop = libraryView.anchorTop(); libraryView = null; }
        if (apiEditor != null) apiEditor.dismiss();
        if (aiEditor != null) aiEditor.dismiss();
        aiEditor = null;
        generation++; loading = false; reloadPending = false; dismissRecordDialog(); releasePlayer(); record = null; recordBuilt = false; renderedAnswer = ""; renderedMessages = "";
        question = null; recordTitle = null; recordMeta = null; detailActions = null; detailComposer = null; summaryControls = null; detailTabs.clear(); apiEditor = null; statusText = null; progress = null; cancelButton = null; retryButton = null;
        selectionCount = null;
        shell = LabUi.column(activity); shell.setBackgroundColor(LabUi.paper(activity));
        shell.setFitsSystemWindows(true);
        shell.setOnApplyWindowInsetsListener((view, insets) -> {
            view.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(), insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            return insets.consumeSystemWindowInsets();
        });
        LinearLayout header = LabUi.row(activity); header.setPadding(dp(12), dp(7), dp(12), dp(7));
        header.addView(LabUi.icon(activity, "back", "返回", this::onBackPressed));
        TextView title = LabUi.title(activity, pageTitle());
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        if ("detail".equals(page)) {
            header.addView(LabUi.icon(activity, "star", "收藏或取消收藏", () -> { if (record != null) favorite(record); }));
            header.addView(LabUi.icon(activity, "more", "更多资料操作", () -> { if (record != null) more(record); }));
        }
        else if (browsing()) {
            header.addView(LabUi.icon(activity, "history", "查看后台任务", () -> navigate("tasks", "", false)));
            final boolean grid = LabConfig.prefs(activity).getBoolean("library_grid", false);
            ImageButton mode = LabUi.icon(activity, grid ? "list" : "grid", grid ? "切换为列表" : "切换为封面网格", () -> {
                boolean next = !LabConfig.prefs(activity).getBoolean("library_grid", false);
                LabConfig.prefs(activity).edit().putBoolean("library_grid", next).apply(); build();
            });
            header.addView(mode);
            header.addView(LabUi.icon(activity, managing ? "close" : "check", managing ? "结束资料管理" : "管理与删除资料", () -> {
                if (deleting) { LabUi.notice(activity, "正在删除资料，请稍候"); return; }
                managing = !managing; selectedRecords.clear(); build();
            }));
        }
        else if ("ai".equals(page)) header.addView(LabUi.icon(activity, "tune", "实验设置", () -> navigate("settings", "", false)));
        shell.addView(header); shell.addView(LabUi.line(activity));
        body = LabUi.column(activity); shell.addView(body, new LinearLayout.LayoutParams(-1, 0, 1)); container.removeAllViews(); container.addView(shell, new FrameLayout.LayoutParams(-1, -1)); shell.requestApplyInsets();
        if ("appearance".equals(page)) {
            LinearLayout content = scrollColumn(body, false);
            content.addView(LabBubbleAppearance.settings(activity));
            content.addView(LabUi.item(activity, "palette", "菜单外观", "颜色、背景模糊与圆角", false, () -> navigate("menu_appearance", "", false)));
        }
        else if ("menu_appearance".equals(page)) LabMenuSettings.build(activity, body);
        else if ("menu_tools".equals(page)) {
            final int ticket = generation; final String owner = scope;
            new LabMenuTools(activity, body, () -> active(ticket, owner));
        }
        else if ("api".equals(page) || "api_edit".equals(page)) {
            final int ticket = generation; final String owner = scope;
            apiEditor = new LabApiSettings(activity, body, "api_edit".equals(page), recordId,
                    () -> active(ticket, owner), this::performBack, id -> navigate("api_edit", id, false));
        }
        else if ("models".equals(page) || "prompts".equals(page)) {
            final int ticket = generation; final String owner = scope;
            aiEditor = new LabAiSettings(activity, body, "prompts".equals(page), () -> active(ticket, owner));
        }
        else if ("subtitles".equals(page)) buildSubtitles();
        else if ("storage".equals(page)) buildStorage();
        else if ("settings".equals(page)) buildSettings();
        else if ("tasks".equals(page)) {
            final int ticket = generation; final String owner = scope;
            tasksView = new LabTasks(activity, body, scope, () -> active(ticket, owner), item -> { if (active(ticket, owner)) navigate("detail", item.id, false); });
        }
        else if (browsing()) buildLibrary();
        else if ("ai".equals(page)) { buildAi(); loadRecord(true); }
        else { buildDetail(); loadRecord(true); }
        shell.post(() -> LabSummaryWindow.restoreAfterReturn(activity));
    }
    private String pageTitle() {
        switch (page) {
            case "appearance": return "浮球与小窗";
            case "menu_appearance": return "菜单外观";
            case "menu_tools": return "编辑菜单";
            case "settings": return "设置";
            case "api": return "API 管理";
            case "api_edit": return recordId.isEmpty() ? "添加 API" : "编辑 API";
            case "models": return "模型与生成参数";
            case "prompts": return "提示词与模板";
            case "subtitles": return "字幕设置";
            case "storage": return "存储管理";
            case "tasks": return "后台任务";
            case "ai": return "AI 解读与追问";
            case "detail": return "视频资料";
            default: return "我的资料库";
        }
    }
    private int dp(float value) { return LabUi.dp(activity, value); }
    private TextView label(String value) { TextView t = LabUi.text(activity, value, 12, LabUi.MUTED); t.setPadding(0, dp(9), 0, dp(7)); return t; }
    private LinearLayout scrollColumn(LinearLayout parent, boolean weighted) {
        ScrollView scroll = new ScrollView(activity); scroll.setFillViewport(false); scroll.setClipToPadding(false);
        LinearLayout content = LabUi.column(activity); content.setPadding(dp(20), dp(14), dp(20), dp(24)); scroll.addView(content);
        parent.addView(scroll, weighted ? new LinearLayout.LayoutParams(-1, 0, 1) : new LinearLayout.LayoutParams(-1, -1)); return content;
    }
    private TextView chip(String text, boolean selected, Runnable action) {
        TextView view = LabUi.textExact(activity, text, 12, selected ? LabUi.paper(activity) : LabUi.ink(activity)); view.setGravity(Gravity.CENTER);
        view.setPadding(dp(14), dp(9), dp(14), dp(9)); view.setBackground(LabUi.touch(activity, selected ? LabUi.ink(activity) : LabUi.surface(activity), 18));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2); lp.setMargins(0, 0, dp(8), dp(8)); view.setLayoutParams(lp);
        view.setFocusable(true); view.setOnClickListener(v -> action.run()); return view;
    }
    private LinearLayout horizontal(LinearLayout parent) {
        HorizontalScrollView scroll = new HorizontalScrollView(activity); scroll.setHorizontalScrollBarEnabled(false);
        LinearLayout row = LabUi.row(activity); scroll.addView(row); parent.addView(scroll); return row;
    }

    private boolean browsing() { return "library".equals(page); }
    private void buildLibrary() {
        LinearLayout content = LabUi.column(activity); content.setPadding(dp(16), dp(4), dp(16), 0); body.addView(content);
        if (!LabConfig.enabled(activity)) {
            content.addView(LabUi.text(activity, "字幕、解读和视频资料，保存在当前账号的资料库。", 14, LabUi.MUTED));
            content.addView(label("先启用浮球，再回到 TikTok 视频中使用。"));
            content.addView(LabUi.button(activity, "启用实验浮球", () -> { LabConfig.setEnabled(activity, true); LabConfig.prefs(activity).edit().putBoolean("bubble_visible", true).apply(); Lab.refresh(activity); build(); }));
        }
        EditText search = LabUi.field(activity, "搜索标题、作者、标签或字幕", false); search.setText(query);
        LinearLayout.LayoutParams searchLp = new LinearLayout.LayoutParams(-1, -2); searchLp.setMargins(0, dp(14), 0, dp(14)); content.addView(search, searchLp);
        search.addTextChangedListener(new TextWatcher() { public void beforeTextChanged(CharSequence s,int a,int c,int f){} public void onTextChanged(CharSequence s,int a,int b,int c){query=s.toString();selectedRecords.clear();paintCards();}public void afterTextChanged(Editable e){} });
        LinearLayout filters = horizontal(content);
        buildLibraryFilters(filters);
        if (managing) buildManagement(content);
        tagsRow = horizontal(content);
        FrameLayout results = new FrameLayout(activity); body.addView(results, new LinearLayout.LayoutParams(-1, 0, 1));
        libraryView = new LabLibraryView(activity, LabConfig.prefs(activity).getBoolean("library_grid", false), new LabLibraryView.Actions() {
            public void play(LabRecord item) { openWatch(item); }
            public void detail(LabRecord item) { if (owns(item)) navigate("detail", item.id, false); }
            public void favorite(LabRecord item) { LabPage.this.favorite(item); }
            public void summary(LabRecord item) { if (owns(item)) LabSummaryWindow.showForRecord(activity, item.copy()); }
            public void more(LabRecord item) { LabPage.this.more(item); }
        });
        results.addView(libraryView, new FrameLayout.LayoutParams(-1, -1)); libraryView.restore(libraryAnchor, libraryTop);
        cards = LabUi.column(activity); cards.setPadding(dp(20), dp(12), dp(20), dp(12)); cards.setBackgroundColor(LabUi.paper(activity));
        results.addView(cards, new FrameLayout.LayoutParams(-1, -1)); cards.addView(label("正在读取资料库…"));
        loadLibrary();
    }
    private void buildLibraryFilters(LinearLayout row) {
        row.removeAllViews();
        for (String value : new String[]{"all", "favorites", "offline"})
            row.addView(chip(value.equals("all") ? "全部" : value.equals("favorites") ? "收藏" : "离线", value.equals(filter), () -> {
                if (value.equals(filter)) return;
                filter = value; selectedRecords.clear(); libraryAnchor = ""; libraryTop = 0; libraryView = null;
                records = new ArrayList<>(); visibleRecords.clear(); offline = new LinkedHashSet<>(); warmedRecords = null;
                build();
            }));
    }
    private void buildManagement(LinearLayout parent) {
        LinearLayout row = LabUi.row(activity);
        selectionCount = label("已选择 " + selectedRecords.size() + " 条");
        row.addView(selectionCount, new LinearLayout.LayoutParams(0, -2, 1));
        row.addView(LabUi.icon(activity, "check", "全选或取消当前筛选结果", () -> {
            if (deleting) return;
            boolean all = !visibleRecords.isEmpty() && selectedRecords.size() == visibleRecords.size(); selectedRecords.clear();
            if (!all) for (LabRecord item : visibleRecords) selectedRecords.add(item.id); paintCards();
        }));
        row.addView(LabUi.icon(activity, "download", "移除选中资料的离线视频", () -> removeSelected(false)));
        row.addView(LabUi.icon(activity, "delete", "删除选中的整条资料", () -> removeSelected(true)));
        parent.addView(row);
    }
    private void removeSelected(boolean everything) {
        if (deleting || !managing || !browsing()) return;
        final List<LabRecord> selected = new ArrayList<>();
        for (LabRecord item : visibleRecords) if (selectedRecords.contains(item.id)) selected.add(item.copy());
        if (selected.isEmpty()) { LabUi.notice(activity, "请先选择资料"); return; }
        final int ticket = generation; final String owner = scope;
        String detail = everything ? "会删除所选资料的字幕、解读、追问、收藏、标签和离线文件，不会删除 TikTok 上的原视频。"
                : "只移除所选资料的离线视频文件，字幕、解读、收藏和标签会保留。";
        showRecordDialog(LabUi.dialog(activity, everything ? "删除 " + selected.size() + " 条资料？" : "移除 " + selected.size() + " 条离线视频？")
                .setMessage(detail + "\n正在运行任务的资料会跳过，请先取消任务并等待停止后再删除。")
                .setPositiveButton(everything ? "删除" : "移除", (d, w) -> {
                    if (!active(ticket, owner) || deleting || !managing) return;
                    deleteSelection(selected, everything);
                }).setNegativeButton("取消", null));
    }
    private void deleteSelection(List<LabRecord> selected, boolean everything) {
        final String owner = scope; final Context app = getApplicationContext();
        final long operation = ++managementOperation; deleting = true; paintCards();
        if (!Lab.enqueue(() -> {
            int done = 0, busy = 0, failed = 0; Set<String> removed = new LinkedHashSet<>();
            for (LabRecord item : selected) {
                if (!owner.equals(LabPlayback.scope())) break;
                try {
                    synchronized (LabJobs.class) {
                        if (!owner.equals(LabPlayback.scope())) break;
                        if (LabJobs.busy(item)) { busy++; continue; }
                        if (everything) LabStore.delete(app, owner, item.id); else LabStore.removeVideo(app, item);
                    }
                    removed.add(item.id); done++;
                } catch (Exception failure) { failed++; }
            }
            final int completed = done, running = busy, errors = failed;
            Lab.MAIN.post(() -> {
                if (everything) LabNativeLibrary.recordsRemoved(owner, removed);
                if (operation != managementOperation || !owner.equals(scope) || !owner.equals(LabPlayback.scope()) || isDestroyed()) return;
                deleting = false; selectedRecords.removeAll(removed);
                LabUi.notice(activity, (everything ? "已删除 " : "已移除 ") + completed + " 条"
                        + (running == 0 ? "" : "；" + running + " 条任务运行中，已跳过") + (errors == 0 ? "" : "；" + errors + " 条失败，可重试"));
                reload(); paintCards();
            });
        })) { deleting = false; paintCards(); LabUi.notice(activity, "后台任务较多，请稍后重试"); }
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
        if (!browsing() || !beginLoad()) return;
        final int ticket = generation; final String owner = scope; final Context app = getApplicationContext();
        if (!Lab.enqueue(() -> {
            try {
                List<LabRecord> loaded = LabStore.list(app, owner); Set<String> videos = new LinkedHashSet<>();
                for (LabRecord item : loaded) if (LabStore.offline(app, item)) videos.add(item.id);
                Lab.MAIN.post(() -> {
                    if (!active(ticket, owner) || !browsing()) return;
                    try { records = loaded; offline = videos; paintTags(); paintCards(); }
                    catch (RuntimeException invalidView) { libraryLoadError(); }
                    finally { finishLoad(ticket, owner); }
                });
            } catch (Exception e) { Lab.MAIN.post(() -> {
                if (!active(ticket, owner) || !browsing()) return;
                try { libraryLoadError(); } finally { finishLoad(ticket, owner); }
            }); }
        })) {
            loading = false; reloadPending = false; libraryLoadError();
        }
    }
    private void libraryLoadError() {
        if (cards == null) return;
        cards.setVisibility(View.VISIBLE); cards.removeAllViews(); cards.addView(label("暂时无法读取资料，请稍后重试。"));
        cards.addView(LabUi.button(activity, "重试", this::loadLibrary));
    }
    private void paintTags() {
        if (tagsRow == null) return; tagsRow.removeAllViews(); Set<String> all = new LinkedHashSet<>(); for (LabRecord item : records) all.addAll(item.tags);
        if (!all.contains(tag)) tag = "";
        if (all.isEmpty()) return;
        tagsRow.addView(chip("所有标签", tag.isEmpty(), () -> { tag = ""; selectedRecords.clear(); paintTags(); paintCards(); }));
        for (String value : all) tagsRow.addView(chip(value, value.equals(tag), () -> { tag = value; selectedRecords.clear(); paintTags(); paintCards(); }));
    }
    private void paintCards() {
        if (cards == null || !browsing()) return;
        cards.removeAllViews(); visibleRecords = LabVideoQueue.filter(records, offline, filter, tag, query);
        int shown = visibleRecords.size();
        Set<String> visible = new LinkedHashSet<>(); for (LabRecord item : visibleRecords) visible.add(item.id);
        selectedRecords.retainAll(visible);
        if (selectionCount != null) selectionCount.setText(deleting ? "正在删除…" : "已选择 " + selectedRecords.size() + " / " + shown + " 条");
        if (libraryView != null) libraryView.selection(managing, selectedRecords, item -> {
            if (deleting || !owns(item)) return;
            if (!selectedRecords.remove(item.id)) selectedRecords.add(item.id); paintCards();
        });
        if (libraryView != null) { libraryView.submit(visibleRecords, offline); libraryView.setVisibility(shown == 0 ? View.GONE : View.VISIBLE); }
        cards.setVisibility(shown == 0 ? View.VISIBLE : View.GONE);
        if (warmedRecords != records) { warmedRecords = records; LabCovers.warm(activity, records, scope); }
        if (shown == 0) {
            LinearLayout empty = LabUi.column(activity); empty.setGravity(Gravity.CENTER);
            empty.setPadding(dp(20), dp(44), dp(20), dp(36));
            TextView heading = LabUi.text(activity, records.isEmpty() ? "资料库还是空的" : "没有找到资料", 18, LabUi.INK);
            heading.setGravity(Gravity.CENTER); empty.addView(heading);
            TextView help = label(records.isEmpty() ? "在视频中点开 Mi 浮球，生成字幕、解读或保存视频后，就会出现在这里。" : "试试其他关键词，或切换筛选条件。");
            help.setGravity(Gravity.CENTER); empty.addView(help);
            if (records.isEmpty()) empty.addView(LabUi.button(activity, "去看视频", () -> Lab.openTikTok(activity)));
            cards.addView(empty);
        }
    }
    private void openWatch(LabRecord selected) { openNative(selected, 0); }
    private void openNative(LabRecord selected, long position) {
        if (!owns(selected)) return;
        if (libraryView != null) { libraryAnchor = libraryView.anchorId(); libraryTop = libraryView.anchorTop(); }
        List<LabRecord> queue = browsing() ? visibleRecords : Collections.singletonList(selected);
        LabNativeLibrary.open(activity, queue, selected.id, position);
    }
    private void favorite(LabRecord selected) { edit(selected, r -> r.favorite = !r.favorite, "已更新收藏"); }
    private boolean owns(LabRecord selected) {
        return selected!=null&&!isFinishing()&&!isDestroyed()&&scope.equals(selected.scope)&&scope.equals(LabPlayback.scope());
    }
    private void dismissRecordDialog() { if(recordDialog!=null){recordDialog.dismiss();recordDialog=null;} }
    private void showRecordDialog(android.app.AlertDialog.Builder builder) { dismissRecordDialog();recordDialog=builder.create();recordDialog.show(); }
    private void download(LabRecord selected) {
        if (!owns(selected)) return;
        final LabRecord snapshot = selected.copy(); final int ticket = generation; final String owner = scope;
        final Context app = getApplicationContext();
        if (!Lab.enqueue(() -> {
            boolean saved = LabStore.offline(app, snapshot);
            Lab.MAIN.post(() -> {
                if (!active(ticket, owner) || !owns(snapshot)) return;
                if (saved) navigate("offline", "", false);
                else if (LabJobs.busy(snapshot)) LabUi.notice(activity, "此视频正在处理，请稍后重试");
                else { LabJobs.download(activity, snapshot); paintStatus(); }
            });
        })) LabUi.notice(activity, "后台任务较多，请稍后重试");
    }
    private void reload() { if (browsing()) loadLibrary(); else if ("detail".equals(page) || "ai".equals(page)) loadRecord(false); }
    private void edit(LabRecord selected, LabStore.Editor editor, String success) {
        if(!owns(selected))return;
        final LabRecord snapshot = selected.copy(); final Context app = getApplicationContext();
        if (!Lab.enqueue(() -> { try {
            if (!snapshot.scope.equals(LabPlayback.scope())) return;
            if (LabStore.updateIfPresent(app, snapshot.scope, snapshot.id, editor) == null) { fail("资料已删除，请重新选择"); return; }
            Lab.MAIN.post(() -> { if (owns(snapshot)) { LabUi.notice(activity, success); reload(); } });
        } catch (Exception e) { Lab.MAIN.post(() -> { if (owns(snapshot)) LabUi.notice(activity, "无法保存修改，请检查存储空间"); }); }
        })) LabUi.notice(activity, "后台任务较多，请稍后重试");
    }

    private void buildDetail() {
        transcript = new LabTranscript(activity, body, scope,
                () -> resumed && container != null && !isFinishing() && !isDestroyed() && "detail".equals(page),
                this::seek, () -> LabPanels.close(activity));
        transcript.restore(transcriptState, recordId); transcriptState = null;
        LinearLayout content = transcript.content;
        recordMeta = label("正在读取资料…"); content.addView(recordMeta);
        recordTitle = LabUi.text(activity, "", 15, LabUi.INK); recordTitle.setMaxLines(descriptionExpanded ? Integer.MAX_VALUE : 2);
        content.addView(recordTitle);
        TextView expand = LabUi.text(activity, descriptionExpanded ? "收起发布描述" : "展开发布描述", 12, LabUi.ink(activity));
        expand.setPadding(0, dp(6), 0, dp(10)); expand.setContentDescription("展开或收起发布描述");
        expand.setOnClickListener(v -> { descriptionExpanded = !descriptionExpanded; recordTitle.setMaxLines(descriptionExpanded ? Integer.MAX_VALUE : 2); expand.setText(descriptionExpanded ? "收起发布描述" : "展开发布描述"); }); content.addView(expand);
        videoBody = LabUi.column(activity); content.addView(videoBody);
        LinearLayout tabs = LabUi.row(activity); String[] keys = {"subtitles", "summary", "ask"}, names = {"字幕", "总结", "追问"};
        for (int i = 0; i < keys.length; i++) {
            final String key = keys[i]; TextView tabView = LabUi.text(activity, names[i], 15, LabUi.INK);
            tabView.setGravity(Gravity.CENTER); tabView.setPadding(dp(8), dp(14), dp(8), dp(14)); tabView.setBackground(LabUi.touch(activity, 0, 6));
            tabView.setOnClickListener(v -> { detailTab = key; paintRecord(); }); tabs.addView(tabView, new LinearLayout.LayoutParams(0, -2, 1)); detailTabs.add(tabView);
        }
        content.addView(tabs); content.addView(LabUi.line(activity)); buildStatus(content);
        transcript.addControls();
        subtitleHint = label(""); content.addView(subtitleHint); detailActions = LabUi.column(activity); content.addView(detailActions);
        subtitlesBody = transcript.rows; content.addView(subtitlesBody);
        summaryControls = LabUi.column(activity); content.addView(summaryControls);
        visual = LabConfig.prefs(activity).getBoolean(LabSummaryWindow.SCREENSHOTS, false);
        summaryControls.addView(toggle("附带视频截图", visual, checked -> { visual = checked; paintRecord(); }));
        summaryControls.addView(LabUi.item(activity, "info", "生成配置与记录", "查看请求预览及上次生效配置", false, this::showAiDetails));
        summaryHint = label(""); summaryControls.addView(summaryHint);
        answerBody = LabUi.column(activity); content.addView(answerBody); messagesBody = LabUi.column(activity); content.addView(messagesBody);
        buildComposer(); detailComposer = (LinearLayout) question.getParent();
        if (resumed) transcript.start();
    }
    private void buildComposer() {
        LinearLayout composer = LabUi.row(activity); composer.setPadding(dp(16), dp(9), dp(12), dp(12)); composer.setBackgroundColor(LabUi.paper(activity));
        question = LabUi.field(activity, "围绕这段视频追问", true); question.setMaxLines(4); question.setFilters(new InputFilter[]{new InputFilter.LengthFilter(4000)});
        composer.addView(question, new LinearLayout.LayoutParams(0, -2, 1)); composer.addView(LabUi.icon(activity, "send", "发送追问", () -> {
            if (record == null) return; EditText draft = question; String value = draft.getText().toString().trim(); if (value.isEmpty()) return;
            LabRecord selected = record.copy(); boolean selectedVisual = visual;
            Lab.confirmAi(activity, selected, () -> { if (!selected.scope.equals(LabPlayback.scope())) return; if (LabJobs.busy(selected)) { LabUi.notice(activity, "此视频正在处理，请稍后追问"); return; } LabJobs.ask(activity, selected, value, selectedVisual); if (question == draft && value.equals(draft.getText().toString().trim())) draft.setText(""); paintStatus(); });
        })); body.addView(composer);
    }
    private void buildAi() {
        LinearLayout content = scrollColumn(body, true); recordTitle = LabUi.text(activity, "", 16, LabUi.INK); recordTitle.setMaxLines(3); content.addView(recordTitle);
        visual = LabConfig.prefs(activity).getBoolean(LabSummaryWindow.SCREENSHOTS, false); buildStatus(content); subtitleHint = label("先生成字幕，再解读"); content.addView(subtitleHint);
        LinearLayout tools = LabUi.row(activity);
        tools.addView(LabUi.icon(activity, "article", "生成或重新生成所选模式解读", this::requestSummary));
        tools.addView(LabUi.icon(activity, "captions", "查看保存的字幕", () -> { if (record != null) navigate("detail", record.id, false); }));
        tools.addView(LabUi.icon(activity, "more", "资料操作", () -> { if (record != null) more(record); })); content.addView(tools);
        summaryHint = label(""); content.addView(summaryHint);
        answerBody = LabUi.column(activity); content.addView(answerBody); content.addView(label("追问记录")); messagesBody = LabUi.column(activity); content.addView(messagesBody);
        buildComposer();
    }
    private void generate() {
        if (!owns(record)) return;
        if (record.sentenceTranslationPending) { retranslate(); return; }
        if (record.bilingualComplete()) { LabUi.notice(activity, "已读取保存的字幕"); return; }
        LabRecord selected = record.copy(); runAi(() -> LabJobs.generate(activity, selected));
    }
    private void summarize() {
        if (!owns(record)) return;
        if (!(visual ? record.visualSummary : record.summary).isEmpty()) { paintRecord(); return; }
        submitSummary(record.copy(), visual, false);
    }
    private void submitSummary(LabRecord selected, boolean selectedVisual, boolean regenerate) {
        if (!LabJobs.canSummarize(selected)) { LabUi.notice(activity, "此视频已在处理或等待总结"); return; }
        final int ticket = generation; final String owner = scope;
        Lab.confirmAi(activity, selected, () -> {
            if (!active(ticket, owner) || !owns(selected)) return;
            if (!LabJobs.summarize(activity, selected, selectedVisual, regenerate)) LabUi.notice(activity, "任务正在处理或队列已满，请稍后重试");
            else LabUi.notice(activity, LabJobs.status(selected));
            paintStatus();
        });
    }
    private void requestSummary() {
        if (!owns(record)) return;
        if (!LabJobs.canSummarize(record)) { LabUi.notice(activity, "此视频已在处理或等待总结"); return; }
        if ((visual ? record.visualSummary : record.summary).isEmpty()) { summarize(); return; }
        final LabRecord selected = record.copy(); final boolean selectedVisual = visual;
        showRecordDialog(LabUi.dialog(activity, "重新生成解读？")
            .setMessage("将使用当前模型" + (selectedVisual ? "并附带视频截图" : "，仅依据字幕") + "生成新版，产生 API 用量。成功后替换此模式的旧解读，失败时保留旧结果。")
            .setPositiveButton("重新生成", (d, w) -> {
                if (!owns(selected) || !selected.id.equals(recordId)) return;
                submitSummary(selected, selectedVisual, true);
            }).setNegativeButton("取消", null));
    }
    private void runAi(Runnable action) {
        if (record == null) return; LabRecord selected = record.copy(); if (LabJobs.busy(selected)) { LabUi.notice(activity, "此视频正在处理"); return; }
        Lab.confirmAi(activity, selected, () -> { if (!selected.scope.equals(LabPlayback.scope())) return; action.run(); paintStatus(); });
    }
    private void buildStatus(LinearLayout parent) {
        LinearLayout row = LabUi.row(activity); statusText = LabUi.text(activity, "", 12, LabUi.MUTED); row.addView(statusText, new LinearLayout.LayoutParams(0, -2, 1));
        retryButton = LabUi.icon(activity, "play", "继续或重试", this::retryCurrent); row.addView(retryButton);
        cancelButton = LabUi.icon(activity, "close", "取消当前任务", () -> { if (record != null) LabJobs.cancel(record); paintStatus(); }); row.addView(cancelButton); parent.addView(row);
        progress = new ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal); progress.setMax(100); progress.setProgressTintList(ColorStateList.valueOf(LabUi.ink(activity))); progress.setProgressBackgroundTintList(ColorStateList.valueOf(LabUi.lineColor(activity))); parent.addView(progress, new LinearLayout.LayoutParams(-1, dp(3)));
    }
    private void retryCurrent() {
        if (record == null) return;
        if ("sentence_translation".equals(LabJobs.kind(record)) || record.sentenceTranslationPending) retranslate();
        else if ("download".equals(LabJobs.kind(record))) download(record);
        else if ("ai".equals(page) || "summary".equals(LabJobs.kind(record)) || "visual".equals(LabJobs.kind(record))) requestSummary();
        else generate();
    }
    private void retranslate() {
        retranslateSelected(record);
    }
    private void retranslateSelected(LabRecord candidate) {
        if (!owns(candidate) || LabJobs.busy(candidate)) return;
        final LabRecord selected = candidate.copy(); final int ticket = generation; final String owner = scope;
        showRecordDialog(LabUi.dialog(activity, "重新按整句翻译？").setMessage("将结合上下文重新翻译完整句子，产生 API 用量。成功后显示新译文；失败或取消时保留已保存的字幕与解读。")
            .setPositiveButton("重新翻译", (d, w) -> { if (!active(ticket, owner) || !owns(selected)) return; Lab.confirmAi(activity, selected, () -> { if (active(ticket, owner) && owns(selected) && !LabJobs.busy(selected)) { LabJobs.retranslateSentences(activity, selected); paintStatus(); } }); }).setNegativeButton("取消", null));
    }
    private void paintStatus() {
        if (record == null || statusText == null) return; boolean working = LabJobs.busy(record); String state = LabJobs.status(record);
        String message = working || !record.error.isEmpty() ? (!state.isEmpty() ? state : record.error) : ""; statusText.setText(message); statusText.setVisibility(message.isEmpty() ? View.GONE : View.VISIBLE); progress.setVisibility(working ? View.VISIBLE : View.GONE); progress.setProgress(Math.max(0, LabJobs.progress(record)));
        cancelButton.setVisibility(working ? View.VISIBLE : View.GONE); retryButton.setVisibility(!working && (!record.error.isEmpty() || record.sentenceTranslationPending) ? View.VISIBLE : View.GONE);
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
                        LabUi.notice(activity, "这条资料已删除或不可读取，已返回资料库");
                        backPages.clear(); backIds.clear(); page = "library"; recordId = ""; autoSummary = false; waitingForSubtitles = false; build(); return;
                    }
                    record = loaded; if ("detail".equals(page) && (!recordBuilt || (playerFile == null) != (file == null))) renderVideo(file);
                    recordBuilt = true; paintRecord();
                    if ("ai".equals(page) && autoSummary && resumed) {
                        autoSummary=false;
                        if(record.summary.isEmpty()&&record.visualSummary.isEmpty()&&LabJobs.canSummarize(record))summarize();
                        waitingForSubtitles=false;
                    }
                } finally { finishLoad(ticket, owner); }
            });
        } catch (Exception e) { Lab.MAIN.post(() -> {
            if (!active(ticket, owner)) return;
            try { LabUi.notice(activity, "无法读取这条资料，请返回资料库后重试"); }
            finally { finishLoad(ticket, owner); }
        }); } })) {
            loading = false; reloadPending = false;
            LabUi.notice(activity, "后台任务较多，请稍后重新打开这条资料");
        }
    }
    private void paintRecord() {
        if (record == null) return; paintStatus();
        List<LabCue> displayed = displayCues();
        subtitleHint.setText(record.bilingualComplete() ? "已保存 · " + displayed.size() + " 段双语字幕" : record.cues.isEmpty() ? "尚无字幕" : "已保存 " + displayed.size() + " 段字幕，可继续完成翻译");
        if ("detail".equals(page)) {
            recordMeta.setText((record.author.isEmpty() ? "" : "@" + record.author + " · ") + "已保存资料" + (record.favorite ? " · 已收藏" : ""));
            recordTitle.setText(title(record));
            boolean subtitles = "subtitles".equals(detailTab), summary = "summary".equals(detailTab), ask = "ask".equals(detailTab);
            for (int i = 0; i < detailTabs.size(); i++) { TextView tabView = detailTabs.get(i); boolean selected = i == (subtitles ? 0 : summary ? 1 : 2); tabView.setTextColor(selected ? LabUi.ink(activity) : LabUi.muted(activity)); tabView.setBackground(LabUi.touch(activity, selected ? LabUi.surface(activity) : 0, 6)); tabView.setSelected(selected); }
            subtitleHint.setVisibility(subtitles ? View.VISIBLE : View.GONE); subtitlesBody.setVisibility(subtitles ? View.VISIBLE : View.GONE);
            summaryControls.setVisibility(summary ? View.VISIBLE : View.GONE); answerBody.setVisibility(summary ? View.VISIBLE : View.GONE); messagesBody.setVisibility(ask ? View.VISIBLE : View.GONE); detailComposer.setVisibility(ask ? View.VISIBLE : View.GONE);
            if (summaryControls.getChildAt(0) != null) summaryControls.getChildAt(0).setEnabled(LabJobs.canSummarize(record));
            detailActions.removeAllViews();
            if (subtitles && !record.bilingualComplete()) detailActions.addView(LabUi.button(activity, record.cues.isEmpty() ? "生成双语字幕" : "继续生成字幕", this::generate));
            if (subtitles && record.bilingualComplete() && record.sentenceTranslationPending) detailActions.addView(LabUi.button(activity, "继续按整句翻译", this::retranslate));
            if (summary) detailActions.addView(LabUi.button(activity, (visual ? record.visualSummary : record.summary).isEmpty() ? "生成总结" : "重新生成总结", this::requestSummary));
            for (int i = 0; i < detailActions.getChildCount(); i++) detailActions.getChildAt(i).setEnabled(summary ? LabJobs.canSummarize(record) : !LabJobs.busy(record));
            transcript.bind(record, displayed, subtitles);
            paintSummary(); paintMessages();
        } else if ("ai".equals(page)) {
            if (recordTitle != null) recordTitle.setText(title(record));
            paintSummary();
            paintMessages();
        }
    }
    private void paintMessages() {
        StringBuilder signature = new StringBuilder(); for (LabRecord.Message message : record.messages) signature.append(message.at).append(message.role).append(message.text);
        if (!signature.toString().equals(renderedMessages) || messagesBody.getChildCount() == 0) {
            renderedMessages = signature.toString(); messagesBody.removeAllViews();
            if (record.messages.isEmpty()) messagesBody.addView(label("围绕这段视频提问；发送后产生 API 用量，记录会自动保存。"));
            for (LabRecord.Message message : record.messages) { messagesBody.addView(label("user".equals(message.role) ? "你" : "AI")); messagesBody.addView(linked(message.text)); }
        }
    }
    private void paintSummary() {
        boolean savedVisual = visual ? !record.visualSummary.isEmpty() : record.summary.isEmpty() && !record.visualSummary.isEmpty();
        String answer = savedVisual ? record.visualSummary : record.summary;
        summaryHint.setText(answer.isEmpty() ? "" : "已读取保存的" + (savedVisual ? "画面解读" : "字幕解读")
            + (savedVisual != visual ? " · 所选模式尚无结果，点击生成总结" : " · 可重新生成") + generationState(savedVisual));
        renderAnswer(answer.isEmpty() ? LabJobs.busy(record) ? "正在处理。完成的字幕和解读会自动保存在这条资料中。" : "点击生成总结内容。" : answer);
    }
    private String generationState(boolean savedVisual) {
        String raw = savedVisual ? record.visualGeneration : record.summaryGeneration;
        if (raw.isEmpty()) return " · 生成配置未知";
        try {
            String before = new org.json.JSONObject(raw).optString("configFingerprint", "");
            if (before.isEmpty()) return " · 生成配置未知";
            return before.equals(LabAiConfig.load(activity).fingerprint()) ? "" : " · 设置已更新，重新生成后应用";
        } catch (Exception unavailable) { return " · 生成配置暂不可读"; }
    }
    private void showAiDetails() {
        showAiDetails(record);
    }
    private void showAiDetails(LabRecord candidate) {
        if (!owns(candidate)) return;
        final LabRecord selected = candidate.copy();
        final boolean current = record != null && record.id.equals(selected.id);
        final boolean selectedVisual = current ? visual : selected.summary.isEmpty() && !selected.visualSummary.isEmpty();
        final String draftQuestion = !current || question == null ? "" : question.getText().toString().trim();
        final int ticket = generation; final String owner = scope;
        showRecordDialog(LabUi.dialog(activity, "生成配置与记录").setItems(
            new String[]{"总结请求预览（不发送）", "追问请求预览（不发送）", "这份总结的生成记录", "最近一次请求记录", "全部请求记录", "总结历史版本"}, (dialog, which) -> {
                if (!active(ticket, owner) || !owns(selected)) return;
                if (which >= 4) { showAiHistory(selected, which == 5, 0); return; }
                if (which == 1 && draftQuestion.isEmpty()) { LabUi.notice(activity, "请先在追问输入框填写问题，再查看预览"); return; }
                final Object origin = recordDialog;
                if (!Lab.enqueue(() -> {
                    String value;
                    try {
                        if (which < 2) {
                            LabAiConfig.Snapshot config = LabAiConfig.load(getApplicationContext());
                            org.json.JSONObject request = LabOpenAi.preview(config, selected, which == 1 ? draftQuestion : null, selectedVisual);
                            value = "使用已保存的配置，不会发送请求。" + (selectedVisual ? "画面仅作占位，实际生成时抽取。" : "")
                                + (selected.bilingualComplete() ? "" : "字幕尚未完成，实际请求会使用完成后的字幕。")
                                + "\n\n" + request.toString(2);
                        } else {
                            boolean savedVisual = selectedVisual ? !selected.visualSummary.isEmpty() : selected.summary.isEmpty() && !selected.visualSummary.isEmpty();
                            String raw = which == 3 ? selected.lastGeneration : savedVisual ? selected.visualGeneration : selected.summaryGeneration;
                            value = raw.isEmpty() ? "这份资料没有对应的生成记录。已有总结仍可正常查看。" : new org.json.JSONObject(raw).toString(2);
                        }
                    } catch (Exception failed) { value = "无法读取配置或构造预览，请检查已保存的模型参数。"; }
                    final String result = value;
                    Lab.MAIN.post(() -> {
                        if (!active(ticket, owner) || !owns(selected) || recordDialog != origin) return;
                        ScrollView scroll = new ScrollView(activity);
                        TextView text = LabUi.text(activity, result, 13, LabUi.INK); text.setTextIsSelectable(true); text.setPadding(dp(20), dp(14), dp(20), dp(20)); scroll.addView(text);
                        showRecordDialog(LabUi.dialog(activity, which < 2 ? "请求预览" : "生成记录").setView(scroll).setPositiveButton("关闭", null));
                    });
                })) LabUi.notice(activity, "后台任务较多，请稍后重试");
            }).setNegativeButton("取消", null));
    }
    private void showAiHistory(LabRecord selected, boolean summaries, int offset) {
        if (!owns(selected)) return;
        final int ticket = generation; final String owner = scope;
        final Object origin = recordDialog;
        if (!Lab.enqueue(() -> {
            LabRecord loaded = null;
            try { if (owner.equals(LabPlayback.scope())) loaded = LabStore.get(getApplicationContext(), owner, selected.id); }
            catch (Exception ignored) { }
            final LabRecord history = loaded;
            Lab.MAIN.post(() -> {
                if (!active(ticket, owner) || !owns(selected) || recordDialog != origin) return;
                if (history == null) { LabUi.notice(activity, "资料已删除或暂时无法读取"); return; }
                int count = summaries ? history.summaries.size() : history.generations.size();
                if (count == 0) { LabUi.notice(activity, "暂无历史记录，之后生成的记录会完整保留"); return; }
                final int first = Math.min(Math.max(0, offset), (count - 1) / 20 * 20);
                int visible = Math.min(20, count - first);
                String[] labels = new String[visible];
                for (int i = 0; i < visible; i++) {
                    int index = count - first - i - 1;
                    long at = summaries ? history.summaries.get(index).at : history.generations.get(index).at;
                    String kind = summaries ? "visual".equals(history.summaries.get(index).kind) ? "画面总结" : "字幕总结" : "请求记录";
                    labels[i] = (index + 1) + " · " + kind + "\n" + java.text.DateFormat.getDateTimeInstance().format(new java.util.Date(at));
                }
                String title = (summaries ? "总结历史版本" : "全部请求记录") + " · " + (first + 1) + "–" + (first + visible) + " / " + count;
                android.app.AlertDialog.Builder builder = LabUi.dialog(activity, title).setItems(labels, (dialog, which) -> {
                    if (!active(ticket, owner) || !owns(history)) return;
                    int index = count - first - which - 1;
                    String raw = summaries ? history.summaries.get(index).generation : history.generations.get(index).report;
                    String value = summaries ? history.summaries.get(index).text : "";
                    try { if (!raw.isEmpty()) value += (value.isEmpty() ? "" : "\n\n生成记录\n") + new org.json.JSONObject(raw).toString(2); }
                    catch (Exception ignored) { value += "\n生成配置暂不可读"; }
                    ScrollView scroll = new ScrollView(activity);
                    TextView text = LabUi.text(activity, value, 13, LabUi.INK); text.setTextIsSelectable(true); text.setPadding(dp(20), dp(14), dp(20), dp(20)); scroll.addView(text);
                    showRecordDialog(LabUi.dialog(activity, summaries ? "历史总结" : "请求记录").setView(scroll)
                        .setNegativeButton("返回记录列表", (d, w) -> { if (active(ticket, owner)) showAiHistory(history, summaries, first); })
                        .setPositiveButton("关闭", null));
                }).setNegativeButton("关闭", null);
                if (first > 0) builder.setNeutralButton("较新记录", (d, w) -> { if (active(ticket, owner)) showAiHistory(history, summaries, first - 20); });
                if (first + visible < count) builder.setPositiveButton("较早记录", (d, w) -> { if (active(ticket, owner)) showAiHistory(history, summaries, first + 20); });
                showRecordDialog(builder);
            });
        })) LabUi.notice(activity, "后台任务较多，请稍后重试");
    }
    private void renderAnswer(String value) { if (value.equals(renderedAnswer)) return; renderedAnswer = value; answerBody.removeAllViews(); answerBody.addView(linked(value)); }
    private TextView linked(String value) {
        TextView text = LabUi.text(activity, "", 15, LabUi.INK); text.setPadding(0, dp(7), 0, dp(12));
        if (record != null) {
            final String owner = record.scope, id = record.id;
            LabSummaryText.bind(text, record, value, position -> seekSummary(owner, id, position));
        } else text.setText(value);
        return text;
    }
    private List<LabCue> displayCues() {
        boolean sentence = LabSubtitleReading.preferred(activity);
        if (record != displayedRecord || sentence != displayedSentence) {
            displayedRecord = record; displayedSentence = sentence;
            displayedCues = LabSubtitleReading.display(record, sentence);
        }
        return displayedCues;
    }
    private String cueText(LabCue cue) { return cue.translation.isEmpty() ? cue.text : cue.text.isEmpty() ? cue.translation : cue.translation + "\n" + cue.text; }
    private void renderVideo(File file) {
        videoBody.removeAllViews(); playerFile = file;
        videoBody.addView(LabUi.item(activity, "play", "播放视频", file == null ? "在 TikTok 中播放" : "已离线 · 在 TikTok 中播放本地视频", false,
                () -> { if (record != null) openWatch(record); }));
        if (startAfterSeek && record != null) {
            startAfterSeek = false; LabRecord selected = record.copy(); long position = savedPosition;
            Lab.MAIN.post(() -> { if (owns(selected)) openNative(selected, position); });
        }
    }
    private void releasePlayer() { playerFile = null; }
    void seekSummary(String owner, String id, long position) {
        if (!owner.equals(scope) || !owner.equals(LabPlayback.scope()) || isFinishing() || isDestroyed()) return;
        if (record != null && id.equals(record.id) && id.equals(recordId)) { seek(position); return; }
        if (browsing()) for (LabRecord item : visibleRecords) if (id.equals(item.id)) {
            if (id.equals(LabPlayback.id()) && LabPlayback.visible(activity) && LabPlayback.seek(id, position)) LabPanels.close(activity);
            else openNative(item, position);
            return;
        }
    }
    private void seek(long position) {
        if (record == null || !record.scope.equals(LabPlayback.scope())) return;
        if (record.id.equals(LabPlayback.id()) && LabPlayback.visible(activity) && LabPlayback.seek(record.id, position)) {
            LabPanels.close(activity); return;
        }
        if (LabNativeLibrary.returnTo(activity, record.id, position)) return;
        openNative(record, position);
    }

    private void more(LabRecord selected) {
        if(!owns(selected))return;
        final LabRecord snapshot = selected.copy();
        String[] actions = {"编辑标签", (offline.contains(snapshot.id) || snapshot.id.equals(recordId) && playerFile != null) ? "查看离线视频" : "保存离线视频", "打开原视频", "导出双语 SRT", "移除离线视频", "删除资料", "重新按整句翻译", "字幕设置", "查看总结小窗", "生成配置与记录"};
        showRecordDialog(LabUi.dialog(activity, "更多资料操作").setItems(actions, (d, which) -> {
            if(!owns(snapshot))return;
            if (which == 0) editTags(snapshot);
            else if (which == 1) download(snapshot);
            else if (which == 2) original(snapshot);
            else if (which == 3) export(snapshot);
            else if (which == 4) remove(snapshot, false);
            else if (which == 5) remove(snapshot, true);
            else if (which == 6) retranslateSelected(snapshot);
            else if (which == 7) navigate("subtitles", "", false);
            else if (which == 8) LabSummaryWindow.showForRecord(activity, snapshot);
            else showAiDetails(snapshot);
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
                LinearLayout content = LabUi.column(activity); content.setPadding(dp(20), dp(12), dp(20), dp(8)); EditText fresh = LabUi.field(activity, "新标签，用逗号分隔", false); fresh.setFilters(new InputFilter[]{new InputFilter.LengthFilter(1000)}); content.addView(fresh);
                showRecordDialog(LabUi.dialog(activity, "编辑标签").setMultiChoiceItems(names.toArray(new String[0]), choices, (d, index, checked) -> choices[index] = checked).setView(content)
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
            Uri uri = Uri.parse(selected.shareUrl); if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null || !(uri.getHost().equalsIgnoreCase("tiktok.com") || uri.getHost().toLowerCase(Locale.ROOT).endsWith(".tiktok.com"))) { LabUi.notice(activity, "原视频链接不可用，请在 TikTok 中找到这段视频"); return; }
            startActivity(new Intent(Intent.ACTION_VIEW, uri).setPackage(getPackageName()));
        } catch (Exception e) { LabUi.notice(activity, "无法打开原视频，请在 TikTok 中找到这段视频"); }
    }
    private void remove(LabRecord selected, boolean everything) {
        if(!owns(selected))return;
        if (LabJobs.busy(selected)) { LabUi.notice(activity, "请先取消此视频任务，等待停止后再删除"); return; }
        showRecordDialog(LabUi.dialog(activity, everything ? "删除这条资料？" : "移除离线视频？").setMessage(everything ? "会删除此账号下的字幕、解读、标签、追问和离线视频。" : "字幕、解读、收藏和标签会保留。")
            .setPositiveButton(everything ? "删除" : "移除", (d, w) -> {
                if(!owns(selected))return;
                if (LabJobs.busy(selected)) { LabUi.notice(activity, "任务正在运行，暂时无法删除"); return; }
                Context app = getApplicationContext(); if (!Lab.enqueue(() -> {
                    try {
                        synchronized (LabJobs.class) {
                            if (!selected.scope.equals(LabPlayback.scope())) return;
                            if (LabJobs.busy(selected)) { fail("任务正在运行，暂时无法删除"); return; }
                            if (everything) LabStore.delete(app, selected.scope, selected.id); else LabStore.removeVideo(app, selected);
                        }
                        Lab.MAIN.post(() -> { if (everything) LabNativeLibrary.recordsRemoved(selected.scope, Collections.singleton(selected.id)); if (!owns(selected)) return; if (everything && recordId.equals(selected.id)) navigate("library", "", false); else reload(); });
                    } catch (Exception e) { fail("删除失败，请检查存储空间后重试"); }
                })) LabUi.notice(activity, "后台任务较多，请稍后重试");
            }).setNegativeButton("取消", null));
    }
    private void export(LabRecord selected) {
        if(!owns(selected))return;
        if (!selected.hasSubtitles()) { LabUi.notice(activity, "请先生成字幕"); return; }
        pendingExportScope = selected.scope; pendingExportId = selected.id; pendingExportMode = LabSubtitleReading.preferred(activity) ? "sentence" : "raw"; String name = selected.id.replaceAll("[^a-zA-Z0-9_-]", "_"); if (name.length() > 80) name = name.substring(0, 80);
        try { startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/x-subrip").putExtra(Intent.EXTRA_TITLE, "Mi-" + name + ".srt"), EXPORT_SRT); }
        catch (Exception e) { pendingExportScope = ""; pendingExportId = ""; LabUi.notice(activity, "系统文件保存界面不可用"); }
    }
    @Override public void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data); if (requestCode != EXPORT_SRT) return;
        String owner = pendingExportScope, id = pendingExportId; final boolean sentenceMode = "sentence".equals(pendingExportMode); pendingExportScope = ""; pendingExportId = ""; Uri uri = data == null ? null : data.getData();
        if (resultCode != Activity.RESULT_OK || id.isEmpty() || uri == null || !"content".equals(uri.getScheme()) || !scope.equals(owner) || !scope.equals(LabPlayback.scope())) return;
        Context app = getApplicationContext(); Lab.io(() -> { try {
            if (!owner.equals(LabPlayback.scope())) return;
            LabRecord selected = LabStore.get(app, owner, id);
            if (selected == null || !selected.hasSubtitles()) throw new IllegalStateException();
            StringBuilder srt = new StringBuilder(); int index = 1; for (LabCue cue : LabSubtitleReading.display(selected, sentenceMode)) { if (cue.endMs <= cue.startMs) continue; srt.append(index++).append('\n').append(srtTime(cue.startMs)).append(" --> ").append(srtTime(cue.endMs)).append('\n').append(cueText(cue)).append("\n\n"); }
            try (OutputStream out = app.getContentResolver().openOutputStream(uri, "wt")) { if (out == null) throw new IllegalStateException(); out.write(srt.toString().getBytes(StandardCharsets.UTF_8)); }
            Lab.MAIN.post(() -> { if (!isFinishing()) LabUi.notice(activity, "已导出双语 SRT"); });
        } catch (Exception e) { fail("字幕导出失败，请重新选择保存位置"); } });
    }
    static String srtTime(long ms) { long value = Math.max(0, ms); return String.format(Locale.ROOT, "%02d:%02d:%02d,%03d", value / 3600000, value / 60000 % 60, value / 1000 % 60, value % 1000); }

    private void buildSettings() {
        LinearLayout content = scrollColumn(body, false);
        content.addView(LabUi.text(activity, "Mi 实验室", 22, LabUi.INK));
        content.addView(label("字幕、总结和资料，按你的习惯设置。"));
        content.addView(toggle("启用 Mi 实验室", LabConfig.enabled(activity), checked -> { LabConfig.setEnabled(activity, checked); Lab.refresh(activity); }));
        TextView apiState = LabUi.text(activity, "正在读取 API 配置…", 12, LabUi.MUTED);
        content.addView(LabUi.item(activity, "key", "API 管理", "保存、编辑与选用 API", false, () -> navigate("api", "", false)));
        content.addView(apiState);
        content.addView(LabUi.item(activity, "tune", "模型与生成参数", "模型、推理程度与输出预算", false, () -> navigate("models", "", false)));
        content.addView(LabUi.item(activity, "text_fields", "提示词与模板", "回答方式与各场景提示词", false, () -> navigate("prompts", "", false)));
        content.addView(LabUi.item(activity, "palette", "浮球与小窗", "显示、大小与透明度", false, () -> navigate("appearance", "", false)));
        content.addView(LabUi.item(activity, "captions", "字幕设置", "语言、字号与字幕窗", false, () -> navigate("subtitles", "", false)));
        content.addView(LabUi.item(activity, "edit", "编辑菜单", "添加、移除与调整工具顺序", false, () -> navigate("menu_tools", "", false)));
        content.addView(LabUi.line(activity));
        content.addView(LabUi.item(activity, "folder", "我的资料库", "已保存的字幕、总结与离线视频", false, () -> navigate("library", "", false)));
        content.addView(LabUi.item(activity, "list", "后台任务", LabJobs.activity(scope), false, () -> navigate("tasks", "", false)));
        content.addView(LabUi.item(activity, "storage", "存储管理", "查看占用与清理临时缓存", false, () -> navigate("storage", "", false)));
        final int ticket = generation; final String owner = scope; final Context app = getApplicationContext();
        if (!Lab.enqueue(() -> {
            String value;
            try { LabConfig.Profiles profiles = LabConfig.profiles(app); value = profiles.entries.size() + " 个已保存 · 当前：" + profiles.selectedName(); }
            catch (Exception e) { value = "API 配置暂不可读取，请进入管理页重试"; }
            final String state = value;
            Lab.MAIN.post(() -> { if (active(ticket, owner)) apiState.setText(state); });
        })) apiState.setText("后台任务较多，进入 API 管理查看");
    }
    private void buildSubtitles() {
        LinearLayout content = scrollColumn(body, false); SharedPreferences prefs = LabConfig.prefs(activity);
        content.addView(toggle("自动显示已有字幕", prefs.getBoolean("auto_captions", true), checked -> prefs.edit().putBoolean("auto_captions", checked).apply()));
        content.addView(toggle("间隔保留上一句", prefs.getBoolean("subtitle_hold_gaps", true), checked -> { prefs.edit().putBoolean("subtitle_hold_gaps", checked).apply(); Lab.refresh(activity); }));
        content.addView(label("字幕间隔继续显示上一句，直到下一句开始；关闭后仍缓冲短暂间隔，暂停时保留当前句。"));
        content.addView(LabUi.item(activity, "language", "字幕语言", "中文 / 原文", false, () -> {
            int current = prefs.getInt("subtitle_mode", 3); boolean[] selected = {(current & 1) != 0, (current & 2) != 0};
            android.app.AlertDialog dialog=LabUi.dialog(activity, "字幕语言").setMultiChoiceItems(new String[]{"中文", "原文"}, selected, (d, i, checked) -> selected[i] = checked).setPositiveButton("保存", null).setNegativeButton("取消", null).create();
            dialog.setOnShowListener(d->dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
                if(!selected[0]&&!selected[1]){LabUi.notice(activity,"请至少保留一种字幕语言");return;}
                prefs.edit().putInt("subtitle_mode",(selected[0]?1:0)|(selected[1]?2:0)).apply();Lab.refresh(activity);dialog.dismiss();
            }));dialog.show();
        }));
        content.addView(LabUi.item(activity, "captions", "分句方式", LabSubtitleReading.preferred(activity) ? "完整句子" : "原始分段", false,
            () -> LabSubtitleAppearance.showSegmentation(activity, () -> { Lab.refresh(activity); build(); })));
        content.addView(toggle("结合上下文整句翻译", prefs.getBoolean("sentence_translation", true), checked -> prefs.edit().putBoolean("sentence_translation", checked).apply()));
        content.addView(label("整句翻译仅影响之后新建或未完成的字幕任务，会保留原始分段，分句不同时可能增加 API 用量。已保存字幕保持原样；可在视频资料的更多操作中重新按整句翻译。"));
        LabSubtitleAppearance appearance = LabSubtitleAppearance.read(prefs);
        content.addView(LabUi.item(activity, "palette", "字幕显示", appearance.orderName() + " · 原 " + appearance.original.size + " / 中 " + appearance.chinese.size + " sp", false,
            () -> LabSubtitleAppearance.show(activity, () -> { Lab.refresh(activity); build(); })));
        buildTranscription(content);
    }
    private void buildTranscription(LinearLayout content) {
        content.addView(label("字幕转写"));
        LinearLayout engineRow=LabUi.row(activity);
        TextView engineName=LabUi.text(activity,transcriberName(),14,LabUi.INK);
        engineRow.addView(LabUi.icon(activity,"mic","选择字幕转写模型",()->chooseTranscriber(engineName)));
        engineRow.addView(engineName,new LinearLayout.LayoutParams(0,-2,1));
        engineRow.addView(LabUi.icon(activity,"info","字幕模型说明",()->LabUi.dialog(activity,"字幕转写模型")
                .setMessage("Whisper 使用语音服务返回的字幕时间戳，是默认选项。\n\nGPT Transcribe 为实验性备选，按约 10 秒片段显示，时间精度较低。\n\n切换只影响新制作的字幕；已有字幕继续复用，未完成任务沿用原模型。\n\nOpenAI 已公告 Whisper 于 2027 年 2 月 26 日停用。")
                .setPositiveButton("知道了",null).show()));
        engineRow.setOnClickListener(v->chooseTranscriber(engineName));content.addView(engineRow);
        content.addView(LabUi.text(activity, "生成时会将所需音频、字幕与所选画面发送到 OpenAI 官方 API，并按你的账户计费。解读和追问会先生成或复用同一份双语字幕。显示已有字幕不产生请求。", 12, LabUi.MUTED));
    }
    private void buildStorage() {
        LinearLayout content = scrollColumn(body, false);
        storageText = LabUi.text(activity, "正在计算当前账号占用…", 14, LabUi.MUTED); content.addView(storageText);
        content.addView(label("已保存的视频、字幕和总结会保留。可在每条资料的菜单中导出字幕、移除视频或删除资料。"));
        content.addView(LabUi.item(activity, "storage", "清理临时缓存", null, false, this::clearTemporary));
        final int ticket = generation; final String owner = scope; final Context app = getApplicationContext();
        if (!Lab.enqueue(() -> {
            long bytes = 0; boolean readable = true;
            try { bytes = LabStore.bytes(app, owner); } catch (Exception e) { readable = false; }
            final String text = readable ? String.format(Locale.ROOT, "当前账号约 %.1f MB", bytes / 1048576.0) : "暂时无法读取占用，请稍后重试";
            Lab.MAIN.post(() -> { if (active(ticket, owner)) storageText.setText(text); });
        })) storageText.setText("后台任务较多，请稍后重试");
    }
    private interface Checked { void accept(boolean checked); }
    private void clearTemporary(){
        if(Lab.anyBusy()){LabUi.notice(activity,"请等待任务结束或取消后再清理");return;}
        LabUi.dialog(activity,"清理临时缓存？").setMessage("已下载的视频、字幕和解读会保留。未完成任务的临时音频会清除，继续时可能需要重新下载视频。")
                .setPositiveButton("清理",(d,w)->{
                    Context app=getApplicationContext();
                    Lab.io(()->{try{
                        synchronized(LabJobs.class){if(Lab.anyBusy()){fail("仍有任务在处理，请稍后清理");return;}LabStore.clearWork(app);}
                        Lab.MAIN.post(()->{if(!isFinishing())LabUi.notice(activity,"已清理临时缓存");});
                    }catch(Exception e){fail("无法清理缓存，请稍后重试");}});
                }).setNegativeButton("取消",null).show();
    }
    private String transcriberName(){return "gpt-transcribe".equals(LabConfig.transcriber(activity))?"GPT Transcribe · 实验性":"Whisper · 默认";}
    private void chooseTranscriber(TextView display){
        String[] models={"whisper-1","gpt-transcribe"};
        int[] choice={"gpt-transcribe".equals(LabConfig.transcriber(activity))?1:0};
        LabUi.dialog(activity,"字幕转写模型").setSingleChoiceItems(new String[]{"Whisper（默认）","GPT Transcribe（实验性）"},choice[0],(d,index)->choice[0]=index)
                .setPositiveButton("保存",(d,w)->{LabConfig.setTranscriber(activity,models[choice[0]]);display.setText(transcriberName());})
                .setNegativeButton("取消",null).show();
    }
    private CheckBox toggle(String label, boolean checked, Checked changed) {
        CheckBox box = new CheckBox(activity); box.setText(label); box.setTextColor(LabUi.ink(activity)); box.setTextSize(14); box.setPadding(0, dp(8), 0, dp(8));
        box.setButtonTintList(new ColorStateList(new int[][]{new int[]{android.R.attr.state_checked},new int[]{}},new int[]{LabUi.ink(activity),LabUi.muted(activity)})); box.setChecked(checked); box.setOnCheckedChangeListener((button, value) -> changed.accept(value)); return box;
    }
    private void slider(String title, String key, int min, int max, int fallback, String unit) {
        LinearLayout content = LabUi.column(activity); content.setPadding(dp(24), dp(12), dp(24), dp(8)); TextView value = label(""); content.addView(value);
        SeekBar slider = new SeekBar(activity); slider.setMax(max - min); slider.setProgress(Math.max(0, Math.min(max - min, LabConfig.prefs(activity).getInt(key, fallback) - min))); value.setText((slider.getProgress() + min) + unit);
        slider.setProgressTintList(ColorStateList.valueOf(LabUi.ink(activity))); slider.setThumbTintList(ColorStateList.valueOf(LabUi.ink(activity))); slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() { public void onProgressChanged(SeekBar bar,int progress,boolean user){value.setText((progress+min)+unit);}public void onStartTrackingTouch(SeekBar bar){}public void onStopTrackingTouch(SeekBar bar){} }); content.addView(slider);
        LabUi.dialog(activity, title).setView(content).setPositiveButton("保存", (d,w) -> { LabConfig.prefs(activity).edit().putInt(key, slider.getProgress() + min).apply(); Lab.refresh(activity); build(); }).setNegativeButton("取消", null).show();
    }
    private void fail(String message) { Lab.MAIN.post(() -> { if (!isFinishing() && !isDestroyed()) LabUi.notice(activity, message); }); }
    private static String title(LabRecord record) { return record.title.isEmpty() ? "视频 " + record.id : record.title; }
    private static String join(List<String> values, String separator) { StringBuilder b = new StringBuilder(); for (String value : values) { if (b.length() > 0) b.append(separator); b.append(value); } return b.toString(); }
}
