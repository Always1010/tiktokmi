package mi.tiktokmi;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.CheckBox;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** Both library layouts recycle only the rows which are visible. */
final class LabLibraryView extends GridView {
    interface Actions {
        void play(LabRecord item);
        void detail(LabRecord item);
        void favorite(LabRecord item);
        void summary(LabRecord item);
        void more(LabRecord item);
    }
    private final Actions actions;
    private final Adapter adapter = new Adapter();
    private List<LabRecord> items = new ArrayList<>();
    private Set<String> offline = java.util.Collections.emptySet();
    private boolean grid;
    private boolean managing;
    private Set<String> selected = java.util.Collections.emptySet();
    private java.util.function.Consumer<LabRecord> toggle;
    private String anchor = "";
    private int anchorTop, restorePosition = -1;

    LabLibraryView(Context context, boolean grid, Actions actions) {
        super(context); this.actions = actions; this.grid = grid;
        setClipToPadding(false); setVerticalScrollBarEnabled(false); setStretchMode(STRETCH_COLUMN_WIDTH);
        configure(); setAdapter(adapter);
    }
    private int dp(float value) { return LabUi.dp(getContext(), value); }
    private void configure() {
        setNumColumns(grid ? 3 : 1); setHorizontalSpacing(dp(grid ? 2 : 0)); setVerticalSpacing(dp(grid ? 2 : 10));
        setPadding(dp(grid ? 0 : 16), dp(grid ? 2 : 8), dp(grid ? 0 : 16), dp(18));
    }
    String anchorId() { int i = getFirstVisiblePosition(); return i >= 0 && i < items.size() ? items.get(i).id : ""; }
    int anchorTop() { return getChildCount() == 0 ? 0 : getChildAt(0).getTop(); }
    void restore(String id, int top) {
        anchor = id; anchorTop = top;
        int index = 0; for (int i = 0; i < items.size(); i++) if (items.get(i).id.equals(id)) { index = i; break; }
        restorePosition = items.isEmpty() ? -1 : grid ? index - index % 3 : index;
        // GridView's inherited setSelectionFromTop can lay out INVALID_POSITION in touch mode.
        // Its own selection path reconciles the touch-mode position before obtaining rows.
        if (restorePosition >= 0) setSelection(restorePosition);
    }
    @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        int position = restorePosition; restorePosition = -1;
        if (position < 0 || position >= items.size()) return;
        View child = getChildAt(position - getFirstVisiblePosition());
        if (child != null) scrollListBy(child.getTop() - anchorTop);
    }
    void submit(List<LabRecord> values, Set<String> saved) {
        String id = items.isEmpty() ? anchor : anchorId(); int top = items.isEmpty() ? anchorTop : anchorTop();
        items = new ArrayList<>(values); offline = saved; adapter.notifyDataSetChanged(); restore(id, top);
    }
    void selection(boolean enabled, Set<String> values, java.util.function.Consumer<LabRecord> action) {
        managing = enabled; selected = values; toggle = action;
    }
    private final class Adapter extends BaseAdapter {
        public int getCount() { return items.size(); }
        public LabRecord getItem(int index) { return items.get(index); }
        public long getItemId(int index) { return index; }
        @Override public int getViewTypeCount() { return 2; }
        @Override public int getItemViewType(int index) { return grid ? 1 : 0; }
        public View getView(int index, View recycled, ViewGroup parent) {
            Tile tile = recycled instanceof Tile && ((Tile) recycled).coverOnly == grid ? (Tile) recycled : new Tile(grid);
            tile.bind(items.get(index)); return tile;
        }
    }
    private final class Tile extends LinearLayout {
        final boolean coverOnly;
        final ImageView image;
        final TextView title, meta, state;
        final LinearLayout buttons;
        final CheckBox check;
        LabRecord item;
        Tile(boolean only) {
            super(LabLibraryView.this.getContext()); coverOnly = only; setOrientation(HORIZONTAL);
            setGravity(Gravity.CENTER_VERTICAL); setBackground(LabUi.touch(getContext(), LabUi.surface(getContext()), only ? 0 : 12));
            setPadding(dp(only ? 0 : 10), dp(only ? 0 : 10), dp(only ? 0 : 8), dp(only ? 0 : 10));
            FrameLayout cover = new FrameLayout(getContext()); cover.setBackgroundColor(LabUi.surface(getContext()));
            TextView placeholder = LabUi.text(getContext(), "▶", 22, LabUi.MUTED); placeholder.setGravity(Gravity.CENTER);
            cover.addView(placeholder, new FrameLayout.LayoutParams(-1, -1));
            image = new ImageView(getContext()); image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            cover.addView(image, new FrameLayout.LayoutParams(-1, -1));
            check = new CheckBox(getContext()); check.setButtonTintList(android.content.res.ColorStateList.valueOf(LabUi.ink(getContext())));
            check.setBackground(LabUi.background(getContext(), LabUi.paper(getContext()), 8));
            cover.addView(check, new FrameLayout.LayoutParams(dp(44), dp(44), Gravity.TOP | Gravity.RIGHT));
            check.setOnClickListener(v -> { if (item != null && toggle != null) toggle.accept(item); });
            addView(cover, only ? new LinearLayout.LayoutParams(-1, -1) : new LinearLayout.LayoutParams(dp(78), dp(104)));
            cover.setContentDescription("播放视频"); cover.setOnClickListener(v -> activate(false));
            cover.setOnLongClickListener(v -> { if (item != null) { if (managing) activate(false); else actions.more(item); } return true; });
            title = LabUi.text(getContext(), "", 14, LabUi.INK); title.setMaxLines(2);
            meta = LabUi.text(getContext(), "", 10, LabUi.MUTED); meta.setMaxLines(1);
            state = LabUi.text(getContext(), "", 10, LabUi.MUTED); state.setMaxLines(2);
            buttons = LabUi.row(getContext());
            if (!only) {
                LinearLayout copy = LabUi.column(getContext()); copy.setPadding(dp(10), 0, 0, 0);
                copy.addView(title); copy.addView(meta); copy.addView(state); copy.addView(buttons);
                addView(copy, new LinearLayout.LayoutParams(0, -2, 1));
                copy.setOnClickListener(v -> activate(true));
            }
            setFocusable(true); setOnClickListener(v -> activate(false));
            setOnLongClickListener(v -> { if (item != null) { if (managing) activate(false); else actions.more(item); } return true; });
        }
        private void activate(boolean detail) {
            if (item == null) return;
            if (managing) { if (toggle != null) toggle.accept(item); }
            else if (detail) actions.detail(item); else actions.play(item);
        }
        @Override protected void onMeasure(int width, int height) {
            if (coverOnly) height = MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(width) * 4 / 3, MeasureSpec.EXACTLY);
            super.onMeasure(width, height);
        }
        void bind(LabRecord record) {
            item = record; String name = record.title.isEmpty() ? "视频 " + record.id : record.title;
            setContentDescription((managing ? selected.contains(record.id) ? "已选择：" : "选择：" : coverOnly ? "播放：" : "视频：") + name); LabCovers.bind(image, record);
            check.setVisibility(managing ? View.VISIBLE : View.GONE); check.setChecked(selected.contains(record.id)); check.setContentDescription("选择资料：" + name);
            buttons.setVisibility(managing ? View.GONE : View.VISIBLE);
            if (coverOnly) return;
            title.setText(name); title.setContentDescription("查看资料：" + name);
            meta.setText((record.author.isEmpty() ? "" : "@" + record.author + " · ") + LabUi.time(record.durationMs));
            String status = LabJobs.busy(record) ? LabJobs.status(record) : !record.error.isEmpty() ? record.error : record.bilingualComplete() ? "双语字幕已保存" : record.cues.isEmpty() ? "尚无字幕" : "字幕待继续";
            state.setText(status + (offline.contains(record.id) ? " · 已离线" : "") + (record.tags.isEmpty() ? "" : "\n#" + android.text.TextUtils.join("  #", record.tags)));
            buttons.removeAllViews();
            View favorite = LabUi.icon(getContext(), "star", record.favorite ? "取消收藏" : "收藏", () -> actions.favorite(item));
            favorite.setAlpha(record.favorite ? 1 : .4f); buttons.addView(favorite);
            if (!record.summary.isEmpty() || !record.visualSummary.isEmpty()) buttons.addView(LabUi.icon(getContext(), "article", "查看总结小窗", () -> actions.summary(item)));
            buttons.addView(LabUi.icon(getContext(), "more", "更多资料操作", () -> actions.more(item)));
        }
    }
}
