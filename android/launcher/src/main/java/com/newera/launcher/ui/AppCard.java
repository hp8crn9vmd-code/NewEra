package com.newera.launcher.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.newera.launcher.R;
import com.newera.launcher.apps.AppEntry;
import com.newera.launcher.apps.IconCache;

/** One tap to the app that the user chose for a task: the map, calls or the voice assistant. */
public final class AppCard extends LinearLayout {
    private final IconCache icons;
    private final int role, unset, glyph;
    private final ImageView icon;
    private final TextView name, detail;
    private Paint road, route;
    private final Path roads = new Path(), way = new Path();

    /** @param role what the app is for, {@code unset} the invitation to choose one */
    public AppCard(Context context, IconCache icons, int role, int unset, int glyph, Runnable open) {
        super(context);
        this.icons = icons;
        this.role = role;
        this.unset = unset;
        this.glyph = glyph;
        setOrientation(VERTICAL);
        setBackground(Ui.glassPressable(context, Ui.CARD_RADIUS_DP));
        int pad = Ui.dp(context, 20);
        setPadding(pad, pad, pad, pad);
        setFocusable(true);
        setOnClickListener(v -> open.run());
        Ui.asButton(this, null);
        icon = new ImageView(context);
        icon.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        addView(icon, new LayoutParams(Ui.dp(context, 56), Ui.dp(context, 56)));
        Ui.iconFeedback(icon);
        addView(new View(context), new LayoutParams(1, 0, 1));
        name = Ui.text(context, "", 21, true, R.color.nl_text);
        name.setMaxLines(2);
        name.setPadding(0, Ui.dp(context, 12), 0, 0);
        addView(name, new LayoutParams(-1, -2));
        detail = Ui.text(context, "", 15, false, R.color.nl_text_muted);
        detail.setSingleLine();
        detail.setPadding(0, Ui.dp(context, 4), 0, 0);
        addView(detail, new LayoutParams(-1, -2));
        bind(null);
    }

    /** A quiet drawing of streets, so that the most used card is found by shape. It is not a live map. */
    public AppCard withStreets() {
        road = line(Ui.color(getContext(), R.color.nl_outline), 5, 110);
        route = line(Ui.color(getContext(), R.color.nl_accent), 5, 120);
        return this;
    }

    private Paint line(int color, float widthDp, int alpha) {
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setStrokeWidth(Ui.dp(getContext(), widthDp));
        paint.setColor(color);
        paint.setAlpha(alpha);
        return paint;
    }

    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        roads.reset();
        way.reset();
        // Streets of the upper right part only: the icon and the name stay on a calm surface.
        roads.moveTo(w * .46f, 0); roads.lineTo(w * .62f, h * .52f); roads.lineTo(w, h * .60f);
        roads.moveTo(w * .80f, 0); roads.lineTo(w * .74f, h * .54f);
        roads.moveTo(w * .53f, h * .22f); roads.lineTo(w, h * .17f);
        way.moveTo(w * .62f, h * .52f); way.lineTo(w * .745f, h * .543f); way.lineTo(w * .78f, h * .195f); way.lineTo(w * .92f, h * .18f);
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (road == null) return;
        int edge = Ui.dp(getContext(), 1);
        canvas.save();
        canvas.clipRect(edge, edge, getWidth() - edge, getHeight() - edge);
        canvas.drawPath(roads, road);
        canvas.drawPath(way, route);
        canvas.restore();
    }

    public void bind(AppEntry app) {
        String task = getContext().getString(role);
        if (app == null) {
            icon.setTag(null); // Invalidate any pending icon load.
            icon.setImageResource(glyph);
            icon.setImageTintList(ColorStateList.valueOf(Ui.color(getContext(), R.color.nl_text_muted)));
            name.setText(task);
            detail.setText(unset);
        } else {
            icon.setImageTintList(null);
            icons.into(icon, app.component);
            name.setText(app.label);
            detail.setText(task);
        }
        // "Phone" needs no second line that says "Phone".
        Ui.visible(detail, app == null || !app.label.equalsIgnoreCase(task));
    }
}
