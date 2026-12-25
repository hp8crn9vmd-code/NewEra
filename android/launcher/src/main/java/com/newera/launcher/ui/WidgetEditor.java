package com.newera.launcher.ui;

import android.app.AlertDialog;
import android.content.Context;
import android.content.ClipData;
import android.view.DragEvent;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import com.newera.launcher.R;
import com.newera.launcher.core.WidgetLayout;
import com.newera.launcher.core.WidgetEditHistory;
import java.util.function.Consumer;

/** Explicit edit transaction. Cancel discards draft; Save writes once. */
public final class WidgetEditor {
    private final WidgetEditHistory history;
    private WidgetLayout draft() { return history.current(); }
    private final Context context;
    private final LinearLayout rows;
    private final int previewWidthDp;
    private final java.util.function.Function<WidgetLayout.Kind,String> preview;
    private record DragToken(WidgetEditor owner,WidgetLayout.Kind kind,long revision){}
    private WidgetEditor(Context context,WidgetLayout current,int previewWidthDp,java.util.function.Function<WidgetLayout.Kind,String> preview){
        this.context=context;history=new WidgetEditHistory(current);this.previewWidthDp=Math.max(1,previewWidthDp);
        this.preview=preview;
        rows=new LinearLayout(context);rows.setOrientation(LinearLayout.VERTICAL);
        int pad=Ui.dp(context,16);rows.setPadding(pad,pad,pad,pad);
        render();
    }
    public static void open(Context context,WidgetLayout current,int previewWidthDp,Consumer<WidgetLayout> save){
        open(context,current,previewWidthDp,save,null);
    }
    /** Preview gives each widget's live content; null where it is not available (the phone editor). */
    public static void open(Context context,WidgetLayout current,int previewWidthDp,Consumer<WidgetLayout> save,
                            java.util.function.Function<WidgetLayout.Kind,String> preview){
        var editor=new WidgetEditor(context,current,previewWidthDp,preview);
        ScrollView scroll=new ScrollView(context);scroll.addView(editor.rows);
        AlertDialog dialog=new AlertDialog.Builder(context).setTitle(R.string.nl_widget_edit)
            .setView(scroll).setNegativeButton(R.string.nl_action_cancel,null)
            .setNeutralButton(R.string.nl_widget_reset,null)
            .setPositiveButton(R.string.nl_widget_save,(d,which)->save.accept(editor.draft())).create();
        dialog.setOnShowListener(d->dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v->{
            editor.apply(WidgetLayout.defaults());
        }));
        dialog.show();
    }
    private void apply(WidgetLayout next){
        if(history.apply(next))render();
    }
    private void render(){
        rows.removeAllViews();
        renderPreview();
        int index=0;
        for(var widget:draft().widgets()){
            LinearLayout card=new LinearLayout(context);card.setOrientation(LinearLayout.VERTICAL);
            int pad=Ui.dp(context,8);card.setPadding(pad,pad,pad,pad);
            card.setBackground(Ui.glass(context,12));
            CheckBox visible=new CheckBox(context);visible.setText(label(widget.kind()));visible.setChecked(widget.visible());
            visible.setEnabled(!widget.visible()||draft().widgets().stream().filter(WidgetLayout.Widget::visible).count()>1);
            visible.setOnCheckedChangeListener((button,on)->apply(draft().change(widget.kind(),on,widget.wide())));
            card.addView(visible);
            LinearLayout tools=new LinearLayout(context);
            Button up=new Button(context);up.setText(R.string.nl_widget_up);up.setEnabled(index>0);
            up.setOnClickListener(v->apply(draft().move(widget.kind(),-1)));
            Button down=new Button(context);down.setText(R.string.nl_widget_down);down.setEnabled(index<draft().widgets().size()-1);
            down.setOnClickListener(v->apply(draft().move(widget.kind(),1)));
            Button size=new Button(context);size.setText(spanLabel(widget.span()));
            size.setOnClickListener(v->apply(draft().change(widget.kind(),widget.visible(),
                    WidgetLayout.nextSpan(widget.span(),WidgetLayout.columns(previewWidthDp)))));
            for(Button b:new Button[]{up,down,size})tools.addView(b,new LinearLayout.LayoutParams(0,-2,1));
            card.addView(tools);
            installDragTarget(card,widget.kind(),false);
            TextView grip=Ui.pill(context,context.getString(R.string.nl_widget_drag));
            grip.setOnLongClickListener(v->beginDrag(v,widget.kind()));
            card.addView(grip,new LinearLayout.LayoutParams(-2,-2));
            LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.bottomMargin=pad;rows.addView(card,p);
            index++;
        }
    }
    private void renderPreview(){
        TextView heading=Ui.text(context,context.getString(R.string.nl_widget_preview),18,true,R.color.nl_text);
        rows.addView(heading);
        TextView hint=Ui.text(context,context.getString(R.string.nl_widget_preview_hint),13,false,R.color.nl_text_muted);
        rows.addView(hint);
        int columns=WidgetLayout.columns(previewWidthDp);
        LinearLayout row=null;int used=0,last=-1;
        for(var cell:draft().cells(previewWidthDp)){
            if(cell.row()!=last){
                if(row!=null&&used<columns)row.addView(new View(context),new LinearLayout.LayoutParams(0,1,columns-used));
                row=new LinearLayout(context);row.setOrientation(LinearLayout.HORIZONTAL);
                rows.addView(row,new LinearLayout.LayoutParams(-1,-2));used=0;last=cell.row();
            }
            String name=context.getString(label(cell.kind()));
            String live=preview==null?null:preview.apply(cell.kind());
            TextView tile=Ui.text(context,name,14,true,R.color.nl_text);
            if(live!=null){
                // Live content from the widget itself, never sample data.
                var text=new android.text.SpannableStringBuilder(name).append('\n');
                int start=text.length();
                text.append(live);
                text.setSpan(new android.text.style.ForegroundColorSpan(Ui.color(context,R.color.nl_text_muted)),start,text.length(),0);
                text.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.NORMAL),start,text.length(),0);
                text.setSpan(new android.text.style.RelativeSizeSpan(.86f),start,text.length(),0);
                tile.setText(text);
                tile.setMaxLines(3);
            }
            tile.setGravity(Gravity.CENTER);tile.setBackground(Ui.glass(context,12));
            int tilePad=Ui.dp(context,6);tile.setPadding(tilePad,tilePad,tilePad,tilePad);
            tile.setContentDescription(live==null?context.getString(R.string.nl_widget_preview_tile,name)
                    :context.getString(R.string.nl_widget_preview_tile_live,name,live));
            tile.setOnLongClickListener(v->beginDrag(v,cell.kind()));
            tile.setOnClickListener(v->{
                for(var widget:draft().widgets())if(widget.kind()==cell.kind()){
                    apply(draft().change(widget.kind(),widget.visible(),WidgetLayout.nextSpan(widget.span(),columns)));break;
                }
            });
            installDragTarget(tile,cell.kind(),columns>1);
            var p=new LinearLayout.LayoutParams(0,Ui.dp(context,preview==null?76:88),cell.span());int gap=Ui.dp(context,4);
            p.setMargins(gap,gap,gap,gap);row.addView(tile,p);used+=cell.span();
        }
        if(row!=null&&used<columns)row.addView(new View(context),new LinearLayout.LayoutParams(0,1,columns-used));
        Button undo=new Button(context);undo.setText(R.string.nl_widget_undo);undo.setEnabled(history.canUndo());
        undo.setOnClickListener(v->{if(history.undo())render();});
        rows.addView(undo,new LinearLayout.LayoutParams(-2,-2));
    }

    private boolean beginDrag(View view,WidgetLayout.Kind kind){
        return view.startDragAndDrop(ClipData.newPlainText("workspace-widget",""),new View.DragShadowBuilder(view),
            new DragToken(this,kind,history.revision()),0);
    }
    private void installDragTarget(View view,WidgetLayout.Kind target,boolean horizontal){
        view.setOnDragListener((v,event)->{
            if(!(event.getLocalState() instanceof DragToken token)||token.owner()!=this)return false;
            switch(event.getAction()){
                case DragEvent.ACTION_DRAG_STARTED:return true;
                case DragEvent.ACTION_DRAG_ENTERED:
                    v.setAlpha(.65f);return true;
                case DragEvent.ACTION_DRAG_EXITED:
                case DragEvent.ACTION_DRAG_ENDED:
                    v.setAlpha(1f);return true;
                case DragEvent.ACTION_DROP:
                    v.setAlpha(1f);
                    boolean after=horizontal?event.getX()>=v.getWidth()/2f:event.getY()>=v.getHeight()/2f;
                    // Rebuild only after Android finishes dispatching the drop.
                    rows.post(()->{if(rows.isAttachedToWindow() && history.drop(token.revision(),token.kind(),target,after))render();});
                    return true;
                default:return true;
            }
        });
    }

    private String spanLabel(int span){
        return span>=WidgetLayout.FULL?context.getString(R.string.nl_widget_wide)
                :span==1?context.getString(R.string.nl_widget_compact):context.getString(R.string.nl_widget_span,span);
    }

    public static int presetLabel(com.newera.launcher.core.WidgetPresets.Preset preset){
        return switch(preset){case DAY->R.string.nl_preset_day;case NIGHT->R.string.nl_preset_night;
            case TRIP->R.string.nl_preset_trip;case COMMUTE->R.string.nl_preset_commute;};
    }

    /** Named layout switcher: a one-tap choice from a fixed list, no editing and no typing. */
    public static void choosePreset(Context context,com.newera.launcher.settings.Prefs prefs){choosePreset(context,prefs,null);}
    public static void choosePreset(Context context,com.newera.launcher.settings.Prefs prefs,Runnable chosen){
        var presets=com.newera.launcher.core.WidgetPresets.Preset.values();
        String[] names=new String[presets.length];
        int selected=0;
        var active=prefs.widgetPresets().active();
        for(int i=0;i<presets.length;i++){names[i]=context.getString(presetLabel(presets[i]));if(presets[i]==active)selected=i;}
        new AlertDialog.Builder(context).setTitle(R.string.nl_widget_preset_choose)
            .setSingleChoiceItems(names,selected,(d,which)->{d.dismiss();prefs.switchWidgetPreset(presets[which]);if(chosen!=null)chosen.run();})
            .setNegativeButton(R.string.nl_action_cancel,null).show();
    }

    public static int label(WidgetLayout.Kind kind){
        return switch(kind){case CLOCK->R.string.nl_widget_clock;case NAVIGATION->R.string.nl_home_navigation;
            case FAVORITES->R.string.nl_home_favorites;case WEATHER->R.string.nl_widget_weather;case MUSIC->R.string.nl_widget_music;case VOICE->R.string.nl_widget_voice;case CONNECTION->R.string.nl_widget_connection;case PHONE->R.string.nl_widget_phone;};
    }
}
