package com.dsr.volyre.vision;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
import java.util.function.IntConsumer;

/**
 * Volvision Studio v3 Drill-Down Tool Map & Clickable Breadcrumb Navigator (Zero-Bounce Edition):
 *  - Persistent ScrollView + bodyCol reused in-place across option refreshes with synchronous OnPreDraw
 *    scroll locking & FOCUS_BLOCK_DESCENDANTS — completely eliminating any UI jump or scroll bounce!
 *  - Breadcrumbs only rebuild when the navigation stack actually changes (zero header flicker).
 */
final class Ds2StudioNav {
    static final class Node {
        final String id;
        final String title;
        final String icon;
        final boolean canFullscreen;
        int scrollY = 0;

        Node(String id, String title, String icon, boolean canFullscreen) {
            this.id = id;
            this.title = title;
            this.icon = icon;
            this.canFullscreen = canFullscreen;
        }
    }

    static final class ToolTile {
        final String id;
        final String icon;
        final String title;
        final String sub;
        final boolean activeDot;
        final boolean canFullscreen;
        final Runnable onClick;

        ToolTile(String id, String icon, String title, String sub, boolean activeDot, boolean canFullscreen, Runnable onClick) {
            this.id = id;
            this.icon = icon;
            this.title = title;
            this.sub = sub;
            this.activeDot = activeDot;
            this.canFullscreen = canFullscreen;
            this.onClick = onClick;
        }
    }

    static final class SubTab {
        final String id, label, icon;
        final boolean canFullscreen;
        final Runnable onSelect;
        SubTab(String id, String label, String icon, boolean canFullscreen, Runnable onSelect) {
            this.id = id; this.label = label; this.icon = icon;
            this.canFullscreen = canFullscreen; this.onSelect = onSelect;
        }
    }

    interface SubTabsProvider {
        List<SubTab> tabsForNode(String nodeId);
    }

    interface ContentBuilder {
        void buildNode(Node node, LinearLayout container);
    }

    private final Context ctx;
    private final DsGlassKit k;
    private final FrameLayout fullscreenHost;
    private final ContentBuilder builder;
    private final List<Node> stack = new ArrayList<>();

    private final LinearLayout rootCol;
    private final FrameLayout backBtn;
    private final LinearLayout crumbRow;
    private final HorizontalScrollView crumbScroll;
    private final FrameLayout fsBtn;
    private final FrameLayout dismissBtn;
    private Runnable onDismiss;
    private final ScrollView activeSv;
    private final LinearLayout bodyCol;
    private final HorizontalScrollView subTabScroll;
    private final LinearLayout subTabRow;
    private SubTabsProvider subTabsProvider;
    private Runnable onPathChanged;

    private String lastCrumbSig = "";
    private boolean suppressScrollRecord = false;
    private boolean isFullscreen = false;
    private FrameLayout fsBackdrop;
    private ViewGroup originalParent;
    private ViewGroup.LayoutParams originalLp;
    private int originalIndex = -1;

    Ds2StudioNav(Context ctx, DsGlassKit k, FrameLayout fullscreenHost, String rootTitle, ContentBuilder builder) {
        this.ctx = ctx;
        this.k = k;
        this.fullscreenHost = fullscreenHost;
        this.builder = builder;

        stack.add(new Node("root", rootTitle, "sparkles", false));

        rootCol = k.column();
        rootCol.setBackground(k.fill(DsGlassKit.PANEL, 14));
        rootCol.setPadding(k.dp(9), k.dp(7), k.dp(9), k.dp(7));

        // Top Breadcrumb Header: [ < ]  Tools › Sub › Tool   [ Expand ]
        LinearLayout topBar = k.rowLayout();
        topBar.setBackground(k.fill(0x1EFFFFFF, 10));
        topBar.setPadding(k.dp(5), k.dp(4), k.dp(5), k.dp(4));

        backBtn = new FrameLayout(ctx);
        backBtn.setBackground(k.fill(0x20FFFFFF, 8));
        backBtn.addView(Ds2StudioIcons.view(ctx, "back", DsGlassKit.GOLD_BRIGHT, 15),
                new FrameLayout.LayoutParams(k.dp(15), k.dp(15), Gravity.CENTER));
        backBtn.setVisibility(View.GONE);
        k.clickable(backBtn, this::popBack);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(k.dp(26), k.dp(24));
        blp.rightMargin = k.dp(5);
        topBar.addView(backBtn, blp);

        crumbScroll = new HorizontalScrollView(ctx);
        crumbScroll.setHorizontalScrollBarEnabled(false);
        crumbScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        crumbRow = k.rowLayout();
        crumbScroll.addView(crumbRow);
        topBar.addView(crumbScroll, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        fsBtn = new FrameLayout(ctx);
        fsBtn.setBackground(k.fill(0x24DFC07A, 8));
        fsBtn.setVisibility(View.GONE);
        k.clickable(fsBtn, this::toggleFullscreen);
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(k.dp(28), k.dp(24));
        flp.leftMargin = k.dp(5);
        topBar.addView(fsBtn, flp);

        dismissBtn = new FrameLayout(ctx);
        dismissBtn.setBackground(k.fill(0x20FFFFFF, 8));
        dismissBtn.addView(Ds2StudioIcons.view(ctx, "close", DsGlassKit.BONE, 13),
                new FrameLayout.LayoutParams(k.dp(13), k.dp(13), Gravity.CENTER));
        dismissBtn.setVisibility(View.GONE);
        k.clickable(dismissBtn, () -> { if (isFullscreen) exitFullscreen(); if (onDismiss != null) onDismiss.run(); });
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(k.dp(26), k.dp(24));
        dlp.leftMargin = k.dp(4);
        topBar.addView(dismissBtn, dlp);

        rootCol.addView(topBar, k.match());

        // Inline Horizontally-Scrollable Sub-of-Sub-Tab Pill Switcher (shown automatically inside category drawers!)
        subTabScroll = new HorizontalScrollView(ctx);
        subTabScroll.setHorizontalScrollBarEnabled(false);
        subTabScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        subTabScroll.setVisibility(View.GONE);
        subTabRow = k.rowLayout();
        subTabRow.setPadding(0, k.dp(2), 0, k.dp(2));
        subTabScroll.addView(subTabRow);
        rootCol.addView(subTabScroll, k.gap(k.match(), 4));

        // Persistent ScrollView + bodyCol (NEVER torn down on refresh -> ZERO scroll bounce!)
        bodyCol = k.column();
        bodyCol.setPadding(0, k.dp(2), k.dp(3), k.dp(12));
        activeSv = k.wrapScrollWithShadows(bodyCol);
        activeSv.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        activeSv.setOnScrollChangeListener((v, sx, sy, osx, osy) -> {
            if (!suppressScrollRecord && !stack.isEmpty()) {
                current().scrollY = sy;
            }
        });
        rootCol.addView(activeSv, k.gap(new LinearLayout.LayoutParams(-1, 0, 1f), 6));
    }

    View view() { return rootCol; }

    void setSubTabsProvider(SubTabsProvider p) { this.subTabsProvider = p; }
    void setOnPathChanged(Runnable r) { this.onPathChanged = r; }
    void setOnDismiss(Runnable r) {
        this.onDismiss = r;
        dismissBtn.setVisibility(r != null ? View.VISIBLE : View.GONE);
    }

    Node current() { return stack.get(stack.size() - 1); }

    String currentId() { return current().id; }

    boolean isIn(String prefix) {
        String id = currentId();
        return id.equals(prefix) || id.startsWith(prefix);
    }

    int depth() { return stack.size(); }

    void push(String id, String title, String icon, boolean canFullscreen) {
        if (currentId().equals(id)) { refreshCurrent(); return; }
        saveCurrentScroll();
        stack.add(new Node(id, title, icon, canFullscreen));
        render();
        if (onPathChanged != null) onPathChanged.run();
    }

    /** Replaces path below root cleanly (e.g., jumping from Layers Drawer into Tools > Text > Font & Layout). */
    void replacePath(Node... nodes) {
        saveCurrentScroll();
        if (isFullscreen) exitFullscreen();
        while (stack.size() > 1) stack.remove(stack.size() - 1);
        if (nodes != null) {
            for (Node n : nodes) if (n != null) stack.add(n);
        }
        render();
        if (onPathChanged != null) onPathChanged.run();
    }

    void popTo(int index) {
        if (index < 0 || index >= stack.size()) return;
        saveCurrentScroll();
        while (stack.size() > index + 1) stack.remove(stack.size() - 1);
        if (stack.size() == 1 && isFullscreen) exitFullscreen();
        render();
        if (onPathChanged != null) onPathChanged.run();
    }

    boolean popBack() {
        if (isFullscreen) { exitFullscreen(); return true; }
        if (stack.size() <= 1) return false;
        popTo(stack.size() - 2);
        return true;
    }

    void resetToRoot() {
        if (isFullscreen) exitFullscreen();
        while (stack.size() > 1) stack.remove(stack.size() - 1);
        stack.get(0).scrollY = 0;
        render();
        if (onPathChanged != null) onPathChanged.run();
    }

    void refreshCurrent() {
        saveCurrentScroll();
        render();
    }

    private void saveCurrentScroll() {
        if (activeSv != null && !stack.isEmpty()) {
            current().scrollY = activeSv.getScrollY();
        }
    }

    void render() {
        rebuildBreadcrumbsIfNeeded();
        final Node cur = current();
        rebuildSubTabs(cur.id);
        backBtn.setVisibility(stack.size() > 1 ? View.VISIBLE : View.GONE);
        fsBtn.setVisibility((cur.canFullscreen || isFullscreen) ? View.VISIBLE : View.GONE);
        updateFsIcon();

        final int keepY = Math.max(0, cur.scrollY);
        suppressScrollRecord = true;
        bodyCol.removeAllViews();
        if (builder != null) builder.buildNode(cur, bodyCol);

        // Lock exact scrollY synchronously BEFORE the very first frame draws -> ZERO visual jump/bounce!
        activeSv.setScrollY(keepY);
        activeSv.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
            @Override public boolean onPreDraw() {
                activeSv.getViewTreeObserver().removeOnPreDrawListener(this);
                int maxScroll = Math.max(0, bodyCol.getHeight() - activeSv.getHeight());
                int target = Math.max(0, Math.min(keepY, maxScroll));
                if (activeSv.getScrollY() != target) {
                    activeSv.setScrollY(target);
                }
                cur.scrollY = target;
                suppressScrollRecord = false;
                return true;
            }
        });
    }

    private void rebuildSubTabs(String curId) {
        if (subTabsProvider == null) {
            subTabScroll.setVisibility(View.GONE);
            return;
        }
        List<SubTab> tabs = subTabsProvider.tabsForNode(curId);
        if (tabs == null || tabs.isEmpty()) {
            subTabScroll.setVisibility(View.GONE);
            return;
        }
        final int keepX = subTabScroll.getScrollX();
        subTabScroll.setVisibility(View.VISIBLE);
        subTabRow.removeAllViews();
        for (int i = 0; i < tabs.size(); i++) {
            final SubTab st = tabs.get(i);
            boolean on = st.id.equals(curId);
            TextView pill = k.text(st.label, 10.5f, on ? 2 : 1, on ? DsGlassKit.INK : DsGlassKit.BONE);
            pill.setSingleLine(true);
            pill.setPadding(k.dp(9), k.dp(4), k.dp(9), k.dp(4));
            pill.setBackground(on ? k.fill(DsGlassKit.GOLD_BRIGHT, 999) : k.fill(0x1CFFFFFF, 999));
            if (st.icon != null && !st.icon.isEmpty()) {
                Ds2StudioIcons.setLeftIcon(k, pill, st.icon, on ? DsGlassKit.INK : DsGlassKit.GOLD_BRIGHT, 11);
            }
            k.clickable(pill, () -> {
                if (on) return;
                if (st.onSelect != null) st.onSelect.run();
            });
            LinearLayout.LayoutParams lp = k.wrap();
            if (i > 0) lp.leftMargin = k.dp(4);
            subTabRow.addView(pill, lp);
        }
        subTabScroll.post(() -> subTabScroll.setScrollX(keepX));
    }

    private void rebuildBreadcrumbsIfNeeded() {
        StringBuilder sig = new StringBuilder();
        for (int i = 0; i < stack.size(); i++) {
            if (i > 0) sig.append('|');
            sig.append(stack.get(i).id).append(':').append(stack.get(i).title);
        }
        String newSig = sig.toString();
        if (newSig.equals(lastCrumbSig)) return;
        lastCrumbSig = newSig;

        crumbRow.removeAllViews();
        for (int i = 0; i < stack.size(); i++) {
            final int idx = i;
            Node n = stack.get(i);
            boolean isLast = (i == stack.size() - 1);
            if (i > 0) {
                TextView sep = k.text(" › ", 12f, 2, DsGlassKit.DIM);
                crumbRow.addView(sep, k.wrap());
            }
            TextView item = k.text(n.title, 11.5f, isLast ? 2 : 1, isLast ? DsGlassKit.GOLD_BRIGHT : DsGlassKit.BONE);
            item.setSingleLine(true);
            item.setPadding(k.dp(7), k.dp(3), k.dp(7), k.dp(3));
            item.setBackground(isLast ? k.fill(0x2EDFC07A, 999) : k.fill(0x14FFFFFF, 999));
            k.clickable(item, () -> { if (!isLast) popTo(idx); });
            crumbRow.addView(item, k.wrap());
        }
        crumbScroll.post(() -> crumbScroll.fullScroll(View.FOCUS_RIGHT));
    }

    void toggleFullscreen() {
        if (isFullscreen) exitFullscreen(); else enterFullscreen();
    }

    private void enterFullscreen() {
        if (isFullscreen || fullscreenHost == null) return;
        ViewGroup p = (ViewGroup) rootCol.getParent();
        if (p == null) return;
        originalParent = p;
        originalLp = rootCol.getLayoutParams();
        originalIndex = p.indexOfChild(rootCol);
        p.removeView(rootCol);

        fsBackdrop = new FrameLayout(ctx);
        fsBackdrop.setBackgroundColor(0xEE05070E);
        fsBackdrop.setClickable(true);
        fsBackdrop.setPadding(k.dp(14), k.dp(10), k.dp(14), k.dp(10));
        rootCol.setBackground(k.fill(DsGlassKit.PANEL_SOLID, 16));
        fsBackdrop.addView(rootCol, new FrameLayout.LayoutParams(-1, -1));
        fullscreenHost.addView(fsBackdrop, new FrameLayout.LayoutParams(-1, -1));
        isFullscreen = true;
        updateFsIcon();
    }

    void exitFullscreen() {
        if (!isFullscreen) return;
        isFullscreen = false;
        if (fsBackdrop != null) {
            fsBackdrop.removeView(rootCol);
            if (fullscreenHost != null) fullscreenHost.removeView(fsBackdrop);
            fsBackdrop = null;
        }
        rootCol.setBackground(k.fill(DsGlassKit.PANEL, 14));
        if (originalParent != null && originalLp != null) {
            int idx = Math.max(0, Math.min(originalParent.getChildCount(), originalIndex));
            originalParent.addView(rootCol, idx, originalLp);
        }
        updateFsIcon();
    }

    private void updateFsIcon() {
        fsBtn.removeAllViews();
        fsBtn.addView(Ds2StudioIcons.view(ctx, isFullscreen ? "collapse" : "expand", DsGlassKit.GOLD_BRIGHT, 14),
                new FrameLayout.LayoutParams(k.dp(14), k.dp(14), Gravity.CENTER));
    }

    /** Renders a compact 2- or 3-column glass Tool Map grid (zero long vertical scrolling!). */
    static void addToolGrid(DsGlassKit k, LinearLayout target, List<ToolTile> tiles, int cols) {
        int c = Math.max(2, Math.min(3, cols));
        LinearLayout row = null;
        for (int i = 0; i < tiles.size(); i++) {
            if (i % c == 0) {
                row = k.rowLayout();
                target.addView(row, k.gap(k.match(), i == 0 ? 2 : 6));
            }
            ToolTile t = tiles.get(i);
            View card = buildTileCard(k, t);
            LinearLayout.LayoutParams lp = k.weight(1);
            if (i % c > 0) lp.leftMargin = k.dp(6);
            row.addView(card, lp);
        }
        if (row != null && tiles.size() % c != 0) {
            int rem = c - (tiles.size() % c);
            for (int r = 0; r < rem; r++) {
                LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(0, k.dp(1), 1f);
                sp.leftMargin = k.dp(6);
                row.addView(new View(k.ctx), sp);
            }
        }
    }

    private static View buildTileCard(DsGlassKit k, ToolTile t) {
        LinearLayout card = k.column();
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        card.setPadding(k.dp(8), k.dp(9), k.dp(8), k.dp(8));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(k.dp(12));
        bg.setColor(t.activeDot ? 0x2ADFC07A : 0x18FFFFFF);
        if (t.activeDot) bg.setStroke(k.dp(1), 0x88DFC07A);
        card.setBackground(bg);

        View ic = Ds2StudioIcons.view(k.ctx, t.icon, t.activeDot ? DsGlassKit.GOLD_BRIGHT : DsGlassKit.BONE, 20);
        card.addView(ic, new LinearLayout.LayoutParams(k.dp(20), k.dp(20)));

        TextView title = k.text(t.title + (t.activeDot ? " •" : ""), 11.5f, 2, t.activeDot ? DsGlassKit.GOLD_BRIGHT : DsGlassKit.BONE);
        title.setGravity(Gravity.CENTER);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        card.addView(title, k.gap(k.match(), 3));

        if (t.sub != null && !t.sub.isEmpty()) {
            TextView sub = k.text(t.sub, 9.5f, 0, DsGlassKit.DIM);
            sub.setGravity(Gravity.CENTER);
            sub.setSingleLine(true);
            sub.setEllipsize(TextUtils.TruncateAt.END);
            card.addView(sub, k.gap(k.match(), 1));
        }

        k.clickable(card, t.onClick);
        return card;
    }

    /** Crisp 1:1 circular color swatch row (NEVER stretches into wide ovals!). */
    static View circleSwatchRow(DsGlassKit k, int[] colors, int selected, IntConsumer onPick) {
        LinearLayout row = k.rowLayout();
        row.setPadding(0, k.dp(2), 0, k.dp(2));
        int dotPx = k.dp(24);
        for (int i = 0; i < colors.length; i++) {
            final int col = 0xFF000000 | (colors[i] & 0xFFFFFF);
            boolean on = (col & 0xFFFFFF) == (selected & 0xFFFFFF);
            FrameLayout cell = new FrameLayout(k.ctx);
            View dot = new View(k.ctx);
            GradientDrawable gd = new GradientDrawable();
            gd.setShape(GradientDrawable.OVAL);
            gd.setColor(col);
            gd.setStroke(k.dp(on ? 3 : 1), on ? DsGlassKit.GOLD_BRIGHT : 0x70FFFFFF);
            dot.setBackground(gd);
            cell.addView(dot, new FrameLayout.LayoutParams(dotPx, dotPx, Gravity.CENTER));
            k.clickable(cell, () -> onPick.accept(col));
            row.addView(cell, new LinearLayout.LayoutParams(0, k.dp(32), 1f));
        }
        return row;
    }
}
