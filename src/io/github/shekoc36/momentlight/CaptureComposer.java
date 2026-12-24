package io.github.shekoc36.momentlight;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Rect;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.ContextThemeWrapper;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** One composer shared by the application and the floating entry points. */
final class CaptureComposer {
    static final String PICKER_LAYER_TAG="capsule_picker_layer";
    private static final int PICKER_CATEGORY=1,PICKER_TIME=2,PICKER_KIND=3;
    interface Host {
        void attach(View view, int x, int y, int width, int height, boolean input);
        void detach(View view);
        void close(boolean saved);
        void requestCalendar();
    }
    private final Context context;
    private final Host host;
    private final boolean overlay;
    private final List<View> pieces=new ArrayList<>();
    private final List<AlertDialog> dialogs=new ArrayList<>();
    private final SharedPreferences draft;
    private EditText editor;
    private FrameLayout paper;
    private TextView categoryText,timeText,kindText,seal;
    private CapsuleGlyph glyph;
    private View picker;
    private ValueAnimator animation;
    private String category="其他",eventName="",customId="",customLabel="",capsuleKind="action";
    private int option=2,daysBefore=0,left,width,menuY,availableHeight,availableWidth,paperTop,customAmount,customUnit,pickerKind;
    private final Rect categoryBounds=new Rect(),timeBounds=new Rect(),kindBounds=new Rect();
    private long eventDate,chosenDue;
    private boolean disposed,closing;

    CaptureComposer(Context context,Host host,boolean overlay){
        this(context,host,overlay,null);
    }
    CaptureComposer(Context context,Host host,boolean overlay,String suggestedKind){
        this.context=context;this.host=host;this.overlay=overlay;
        draft=context.getSharedPreferences("capture_draft",Context.MODE_PRIVATE);
        category=draft.getString("category","其他");option=draft.getInt("option",2);
        capsuleKind="inspiration".equals(draft.getString("kind","action"))?"inspiration":"action";
        if(draft.getString("body","").trim().isEmpty()&&suggestedKind!=null)capsuleKind="inspiration".equals(suggestedKind)?"inspiration":"action";
        if(option<0||option>Schedule.CUSTOM)option=2;
        eventName=draft.getString("eventName","");eventDate=draft.getLong("eventDate",0);
        daysBefore=draft.getInt("daysBefore",0);chosenDue=draft.getLong("due",0);
        customId=draft.getString("customId","");customLabel=draft.getString("customLabel","");
        customAmount=draft.getInt("customAmount",0);customUnit=draft.getInt("customUnit",0);
        if(option==Schedule.CUSTOM&&(customAmount<1||customUnit<0||customUnit>2)){option=2;chosenDue=0;}
        if(chosenDue==0)chosenDue=resolveDue(System.currentTimeMillis());
    }
    private int dp(float n){return Ui.dp(context,n);}
    void show(int screenWidth,int screenHeight){
        availableHeight=screenHeight;availableWidth=screenWidth;
        boolean compact=screenHeight<dp(650);
        width=Math.min(screenWidth-dp(36),dp(414));left=(screenWidth-width)/2;
        int top=compact?dp(8):Math.min(dp(44),Math.max(dp(12),(int)(screenHeight*.045f)));
        try(Store db=new Store(context)){if(!db.categories().contains(category))category="其他";}
        persistSelection();
        // No overall surface: each piece is its own transparent overlay window.
        glyph=new CapsuleGlyph(context);glyph.setContentDescription("打开的胶囊");
        attach(glyph,left+(width-dp(156))/2,top,dp(156),dp(compact?40:62),false);
        FrameLayout close=new FrameLayout(context);LineIcon x=new LineIcon(context,"close");x.setColor(Ui.muted(context));
        FrameLayout.LayoutParams xp=new FrameLayout.LayoutParams(dp(30),dp(30),Gravity.CENTER);
        x.setPadding(dp(8),dp(8),dp(8),dp(8));x.setBackground(Ui.pill(context,Ui.card(context)));close.addView(x,xp);
        close.setContentDescription("收起记录，保留草稿");close.setOnClickListener(v->close(false,null));
        attach(close,left+width-dp(44),top+dp(7),dp(44),dp(48),false);

        int paperY=top+dp(compact?46:72),paperHeight=dp(compact?106:154);paperTop=paperY;
        paper=new FrameLayout(context);paper.setBackground(Ui.paper(context,false));
        editor=new EditText(context);editor.setId(View.generateViewId());editor.setTextColor(Ui.ink(context));editor.setHintTextColor(Ui.muted(context));
        editor.setTextSize(16);editor.setTypeface(android.graphics.Typeface.create("sans-serif",0));
        editor.setBackgroundColor(Color.TRANSPARENT);editor.setGravity(Gravity.TOP);editor.setPadding(dp(20),dp(18),dp(20),dp(6));
        editor.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE|android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        editor.setSingleLine(false);editor.setMaxLines(4);editor.setHorizontallyScrolling(false);
        editor.setHint("刚才，一闪而过的念头…");editor.setContentDescription("记录灵感");
        FrameLayout.LayoutParams ep=new FrameLayout.LayoutParams(-1,-1);ep.bottomMargin=dp(38);paper.addView(editor,ep);
        LinearLayout foot=new LinearLayout(context);foot.setGravity(Gravity.CENTER_VERTICAL);foot.setPadding(dp(20),0,dp(20),dp(6));
        kindText=Ui.text(context,"行动  ⌄",11,true);kindText.setGravity(Gravity.CENTER);kindText.setTextColor(0xff242421);kindText.setBackground(Ui.shape(Ui.accent(),dp(16),0));
        kindText.setOnClickListener(v->showKinds());foot.addView(kindText,new LinearLayout.LayoutParams(dp(76),dp(28)));
        kindBounds.set(left+dp(20),paperY+paperHeight-dp(36),left+dp(100),paperY+paperHeight-dp(4));
        TextView privacy=Ui.text(context,"  只留在设备",10,false);privacy.setTextColor(Ui.muted(context));privacy.setSingleLine(true);privacy.setEllipsize(android.text.TextUtils.TruncateAt.END);foot.addView(privacy,new LinearLayout.LayoutParams(0,-2,1));
        TextView count=Ui.text(context,"0 字",10,false);count.setTextColor(Ui.muted(context));foot.addView(count);
        FrameLayout.LayoutParams fp=new FrameLayout.LayoutParams(-1,dp(32),Gravity.BOTTOM);fp.bottomMargin=dp(4);paper.addView(foot,fp);
        editor.setText(draft.getString("body",""));count.setText(editor.length()+" 字");editor.setSelection(editor.length());
        editor.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int a,int c,int f){} public void onTextChanged(CharSequence s,int a,int b,int c){if(closing||disposed)return;count.setText(s.length()+" 字");draft.edit().putString("body",s.toString()).apply();dismissPickerIfOpen();}public void afterTextChanged(Editable e){}});
        attach(paper,left,paperY,width,paperHeight,true);

        int choiceY=paperY+paperHeight+dp(10),gap=dp(9);
        int catWidth=Math.min(dp(128),(width-gap)/2),timeWidth=Math.min(dp(164),width-catWidth-gap);
        categoryBounds.set(left,choiceY,left+catWidth,choiceY+dp(44));timeBounds.set(left+catWidth+gap,choiceY,left+catWidth+gap+timeWidth,choiceY+dp(44));
        LinearLayout cat=choice("tag");categoryText=Ui.text(context,category,13,false);categoryText.setSingleLine(true);categoryText.setEllipsize(android.text.TextUtils.TruncateAt.END);addChoiceText(cat,categoryText);cat.setContentDescription("选择分类");cat.setOnClickListener(v->showCategories());
        attach(cat,left,choiceY,catWidth,dp(44),false);
        LinearLayout time=choice("clock");timeText=Ui.text(context,"随机掉落",13,false);timeText.setSingleLine(true);timeText.setEllipsize(android.text.TextUtils.TruncateAt.END);addChoiceText(time,timeText);time.setContentDescription("选择提醒时间");time.setOnClickListener(v->showTimes());
        attach(time,left+catWidth+gap,choiceY,timeWidth,dp(44),false);
        menuY=choiceY+dp(50);
        seal=Ui.primary(context,"封存这一刻    →");seal.setContentDescription("封存这一刻");seal.setOnClickListener(v->save());
        attach(seal,left+width-dp(156),choiceY+dp(62),dp(156),dp(48),false);
        updateKindLabel();
        updateTimeLabel();
        editor.requestFocus();
        animateComposer(true,()->editor.post(()->{
            if(!disposed&&!closing&&editor.hasFocus()){
                ((InputMethodManager)context.getSystemService(Context.INPUT_METHOD_SERVICE))
                        .showSoftInput(editor,InputMethodManager.SHOW_IMPLICIT);
            }
        }));
    }
    private LinearLayout choice(String icon){LinearLayout row=new LinearLayout(context);row.setGravity(Gravity.CENTER_VERTICAL);row.setPadding(dp(13),0,dp(11),0);row.setBackground(Ui.pill(context,Ui.card(context)));LineIcon i=new LineIcon(context,icon);i.setColor(Ui.muted(context));row.addView(i,new LinearLayout.LayoutParams(dp(14),dp(14)));return row;}
    private void addChoiceText(LinearLayout row,TextView text){text.setPadding(dp(7),0,dp(4),0);row.addView(text,new LinearLayout.LayoutParams(0,-2,1));LineIcon down=new LineIcon(context,"chevron");down.setColor(Ui.muted(context));row.addView(down,new LinearLayout.LayoutParams(dp(12),dp(12)));}
    private void attach(View view,int x,int y,int w,int h,boolean focus){host.attach(view,x,y,w,h,focus);pieces.add(view);}
    private void hidePicker(){if(picker!=null){host.detach(picker);pieces.remove(picker);picker=null;}pickerKind=0;}
    boolean dismissPickerIfOpen(){if(picker==null)return false;hidePicker();return true;}
    private void persistSelection(){draft.edit().putString("kind",capsuleKind).putString("category",category).putInt("option",option).putString("eventName",eventName).putLong("eventDate",eventDate).putInt("daysBefore",daysBefore).putLong("due",chosenDue).putString("customId",customId).putString("customLabel",customLabel).putInt("customAmount",customAmount).putInt("customUnit",customUnit).apply();}
    private void updateKindLabel(){
        boolean inspiration="inspiration".equals(capsuleKind);
        kindText.setText(inspiration?"灵感  ⌄":"行动  ⌄");kindText.setContentDescription("胶囊类型："+(inspiration?"灵感收藏，金句与构思":"行动胶囊，想去做的事")+"，点按切换");
        editor.setHint(inspiration?"留下一句金句，或一个了不起的构思…":"刚才，一闪而过的念头…");
        seal.setText(inspiration?"收藏这一刻    →":"封存这一刻    →");seal.setContentDescription(inspiration?"收藏这份灵感":"封存这一刻");
    }
    private void showKinds(){
        showMenu(PICKER_KIND,"留下期待，也收藏闪念",java.util.Arrays.asList("行动 · 想去做","灵感 · 金句与构思"),n->{capsuleKind=n==1?"inspiration":"action";updateKindLabel();persistSelection();});
    }
    private String customRule(){return customAmount+new String[]{"分钟","小时","天"}[customUnit]+"后";}
    private long resolveDue(long now){return option==Schedule.CUSTOM?TimePresets.dueFrom(customAmount,customUnit,now):Schedule.dueAt(option,daysBefore,eventDate,now);}
    private void updateTimeLabel(){
        if(option==Schedule.CUSTOM){timeText.setText(customLabel);timeText.setContentDescription(customLabel+"，"+customRule());return;}
        if(option==3){timeText.setText(new SimpleDateFormat("MM月dd日",Locale.getDefault()).format(new Date(chosenDue)));timeText.setContentDescription(eventName+"，"+new SimpleDateFormat("MM月dd日 HH:mm",Locale.getDefault()).format(new Date(chosenDue))+"提醒");return;}
        timeText.setText(Schedule.OPTIONS[option]);timeText.setContentDescription(option==4||option==5?eventName+"，"+new SimpleDateFormat("MM月dd日 HH:mm",Locale.getDefault()).format(new Date(chosenDue))+"提醒":Schedule.OPTIONS[option]);
    }
    private void showMenu(int kind,String title,List<String> values,java.util.function.IntConsumer select){
        if(closing||disposed)return;if(picker!=null&&pickerKind==kind){hidePicker();return;}hidePicker();
        LinearLayout list=new LinearLayout(context);list.setOrientation(1);list.setPadding(dp(12),dp(8),dp(12),dp(8));
        TextView head=Ui.text(context,title,11,false);head.setTextColor(Ui.muted(context));head.setPadding(dp(8),dp(5),0,dp(8));list.addView(head);
        LinearLayout row=null;
        for(int i=0;i<values.size();i++){final int n=i;if(i%2==0){row=new LinearLayout(context);list.addView(row);}TextView item=Ui.text(context,values.get(i),13,false);item.setSingleLine(true);item.setEllipsize(android.text.TextUtils.TruncateAt.END);item.setContentDescription(values.get(i));item.setGravity(Gravity.CENTER_VERTICAL);item.setPadding(dp(10),0,dp(7),0);item.setMinHeight(dp(43));LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,dp(44),1);row.addView(item,p);item.setBackground(Ui.shape(Ui.card(context),dp(12),0));item.setOnClickListener(v->{hidePicker();select.accept(n);});}
        ScrollView sc=new ScrollView(context);sc.setFillViewport(false);sc.setBackground(Ui.softCard(context));sc.setClipToOutline(true);sc.setElevation(dp(6));sc.addView(list);
        int menuHeight=Math.min(dp(172),dp(40+44*((values.size()+1)/2)));
        int y=menuY;
        if(y+menuHeight>availableHeight*.6f){hideKeyboard();y=paperTop;menuHeight=Math.min(menuHeight,Math.max(dp(88),categoryBounds.top-y-dp(8)));}
        FrameLayout layer=new FrameLayout(context);layer.setTag(PICKER_LAYER_TAG);layer.setBackgroundColor(Color.TRANSPARENT);
        layer.setContentDescription("轻点空白收起菜单");layer.setOnClickListener(v->hidePicker());
        layer.setOnTouchListener((v,event)->{
            // Consume the complete gesture. Removing this layer never forwards its tap to the app below.
            if(event.getActionMasked()==MotionEvent.ACTION_UP){
                int x=Math.round(event.getX()),touchY=Math.round(event.getY());
                if(categoryBounds.contains(x,touchY)){if(pickerKind==PICKER_CATEGORY)hidePicker();else showCategories();}
                else if(timeBounds.contains(x,touchY)){if(pickerKind==PICKER_TIME)hidePicker();else showTimes();}
                else if(kindBounds.contains(x,touchY)){if(pickerKind==PICKER_KIND)hidePicker();else showKinds();}
                else v.performClick();
            }
            return true;
        });
        FrameLayout.LayoutParams menu=new FrameLayout.LayoutParams(width,Math.min(menuHeight,Math.max(dp(88),availableHeight-y-dp(24))));menu.leftMargin=left;menu.topMargin=y;
        layer.addView(sc,menu);picker=layer;pickerKind=kind;
        attach(layer,0,0,availableWidth,availableHeight,false);
        UiMotion.reveal(sc,5,155);
    }
    private void showCategories(){List<String> values;try(Store db=new Store(context)){values=db.categories();}showMenu(PICKER_CATEGORY,"放进哪个分类",values,n->{category=values.get(n);categoryText.setText(category);persistSelection();});}
    private void showTimes(){
        int[] builtins=Schedule.PICKER_ORDER;List<String> values=new ArrayList<>();for(int value:builtins)values.add(Schedule.OPTIONS[value]);
        List<TimePresets.Preset> presets=TimePresets.list(context);for(TimePresets.Preset preset:presets)values.add(preset.label+" · "+preset.amount+new String[]{"分钟","小时","天"}[preset.unit]+"后");
        showMenu(PICKER_TIME,"让它在合适的时候回来",values,n->{
            if(n>=builtins.length){TimePresets.Preset preset=presets.get(n-builtins.length);option=Schedule.CUSTOM;customId=preset.id;customLabel=preset.label;customAmount=preset.amount;customUnit=preset.unit;chosenDue=preset.dueFrom(System.currentTimeMillis());daysBefore=0;eventDate=0;eventName="";updateTimeLabel();persistSelection();return;}
            int selected=builtins[n];
            if(selected==3){pickDate();return;}
            if(selected==4||selected==5){pickHoliday(selected);return;}
            long due=Schedule.due(selected,0,0);if(due<=System.currentTimeMillis()){Toast.makeText(context,"今晚 20:00 已经过了，请选择其他时间",Toast.LENGTH_LONG).show();return;}
            option=selected;daysBefore=0;eventDate=0;eventName="";chosenDue=due;updateTimeLabel();persistSelection();
        });
    }
    private Context dialogContext(){return new ContextThemeWrapper(context,Ui.dark(context)?android.R.style.Theme_Material_Dialog_Alert:android.R.style.Theme_Material_Light_Dialog_Alert);}
    private void showDialog(AlertDialog dialog){if(disposed)return;if(overlay)dialog.getWindow().setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY);dialogs.add(dialog);dialog.setOnDismissListener(d->dialogs.remove(dialog));dialog.show();}
    private void pickDate(){Calendar c=Calendar.getInstance();DatePickerDialog dialog=new DatePickerDialog(dialogContext(),(v,y,m,d)->{Calendar event=Calendar.getInstance();event.set(y,m,d,18,0,0);event.set(Calendar.MILLISECOND,0);selectCalendarDate(3,event.getTimeInMillis(),"自选日期");},c.get(Calendar.YEAR),c.get(Calendar.MONTH),c.get(Calendar.DAY_OF_MONTH));dialog.getDatePicker().setMinDate(System.currentTimeMillis()-1000);showDialog(dialog);}
    private void pickHoliday(int selected){
        if(!FeaturePrefs.calendarEnabled(context)){Toast.makeText(context,"日历读取已关闭，请在设置中开启",Toast.LENGTH_LONG).show();return;}
        if(!HolidayCalendar.permitted(context)){host.requestCalendar();return;}
        List<HolidayCalendar.Event> events=HolidayCalendar.upcoming(context);
        if(events.isEmpty()){Toast.makeText(context,"手机日历尚无可读取的假期，请先订阅假期日历，或选择自选日期",Toast.LENGTH_LONG).show();return;}
        String[] names=new String[events.size()];SimpleDateFormat format=new SimpleDateFormat("MM月dd日",Locale.getDefault());
        for(int i=0;i<events.size();i++){HolidayCalendar.Event event=events.get(i);long due=Schedule.due(selected,selected==5?2:0,event.start);names[i]=format.format(new Date(event.start))+"  "+event.title+"\n"+format.format(new Date(due))+" 18:00 提醒";}
        showDialog(new AlertDialog.Builder(dialogContext()).setTitle(selected==5?"节假日前两天提醒":"节假日当天提醒").setItems(names,(d,n)->selectCalendarDate(selected,events.get(n).start,events.get(n).title)).setNegativeButton("取消",null).create());
    }
    private void selectCalendarDate(int selected,long event,String name){int lead=selected==5?2:0;long due=Schedule.due(selected,lead,event);if(due<=System.currentTimeMillis()){Toast.makeText(context,selected==5?"这个假期的前两天已经过去，请选择下一个假期":"这个提醒时间已经过去，请重新选择",Toast.LENGTH_LONG).show();return;}option=selected;eventDate=event;eventName=name;daysBefore=lead;chosenDue=due;updateTimeLabel();persistSelection();}
    private void animateComposer(boolean opening,Runnable after){
        if(animation!=null)animation.cancel();
        if(!ValueAnimator.areAnimatorsEnabled()){
            glyph.setOpenFraction(opening?1f:0f);
            after.run();
            return;
        }
        List<View> panels=new ArrayList<>(pieces);
        panels.remove(glyph);
        float initialShell=glyph.getOpenFraction();
        float[] alpha=new float[panels.size()];
        float[] offset=new float[panels.size()];
        for(int i=0;i<panels.size();i++){
            View panel=panels.get(i);
            alpha[i]=opening?0f:panel.getAlpha();
            offset[i]=opening?-dp(12):panel.getTranslationY();
            panel.setAlpha(alpha[i]);
            panel.setTranslationY(offset[i]);
        }
        ValueAnimator motion=ValueAnimator.ofFloat(0f,1f);
        animation=motion;
        motion.setDuration(opening?285:230);
        motion.setInterpolator(UiMotion.EASE_OUT);
        motion.addUpdateListener(tick->{
            float progress=(float)tick.getAnimatedValue();
            float shellProgress=opening?Math.min(1f,progress*1.25f):Math.max(0f,(progress-.15f)/.85f);
            float panelProgress=opening?Math.max(0f,(progress-.16f)/.84f):Math.min(1f,progress*1.2f);
            glyph.setOpenFraction(initialShell+((opening?1f:0f)-initialShell)*shellProgress);
            for(int i=0;i<panels.size();i++){
                panels.get(i).setAlpha(alpha[i]+((opening?1f:0f)-alpha[i])*panelProgress);
                panels.get(i).setTranslationY(offset[i]+((opening?0f:-dp(12))-offset[i])*panelProgress);
            }
        });
        motion.addListener(new AnimatorListenerAdapter(){
            private boolean cancelled;
            @Override public void onAnimationCancel(Animator animator){cancelled=true;}
            @Override public void onAnimationEnd(Animator animator){
                if(animation==motion)animation=null;
                if(!cancelled&&!disposed)after.run();
            }
        });
        motion.start();
    }

    void close(boolean saved,String message){
        if(closing||disposed)return;
        closing=true;
        hidePicker();
        hideKeyboard();
        editor.setEnabled(false);
        for(View piece:pieces)piece.setEnabled(false);
        animateComposer(false,()->{
            if(message!=null)Toast.makeText(context,message,Toast.LENGTH_SHORT).show();
            host.close(saved);
        });
    }
    private void save(){
        if(closing||disposed)return;String body=editor.getText().toString().trim();if(body.isEmpty()){editor.setError("留下一点什么，再封存");editor.requestFocus();return;}
        long now=System.currentTimeMillis();
        if(option==Schedule.CUSTOM||option==8||option==0||option==1||option==7||chosenDue<=now){chosenDue=resolveDue(now);if(chosenDue<=now){Toast.makeText(context,"提醒时间已过去，请重新选择",Toast.LENGTH_LONG).show();return;}}
        String schedule=option==Schedule.CUSTOM?customLabel+" · "+customRule():(option>=3&&option<=5?eventName+(daysBefore==0?" · 当天":" · 提前 "+daysBefore+" 天"):Schedule.OPTIONS[option]);
        long id;
        try(Store db=new Store(context)){
            id=db.add(body,category,schedule,chosenDue,capsuleKind);if(id<0)throw new IllegalStateException("insert failed");
        }catch(RuntimeException e){Toast.makeText(context,"未能封存，请稍后再试",Toast.LENGTH_LONG).show();return;}
        // The queue must see the committed capsule. A scheduling failure must not discard
        // an already saved thought or leave a draft that can create a second copy.
        boolean scheduled=true;
        try{ReminderReceiver.schedule(context,id,chosenDue);}catch(RuntimeException error){scheduled=false;android.util.Log.e("CapsuleCapture","Saved capsule but could not arrange reminder",error);}
        draft.edit().clear().apply();
        close(true,scheduled?"已经封存。":"胶囊已保存，提醒安排失败，请查看功能自检。");
    }
    private void hideKeyboard(){if(editor!=null)((InputMethodManager)context.getSystemService(Context.INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(editor.getWindowToken(),0);}
    void dispose(){if(disposed)return;disposed=true;if(animation!=null)animation.cancel();hideKeyboard();for(AlertDialog dialog:new ArrayList<>(dialogs))dialog.dismiss();for(View p:new ArrayList<>(pieces)){p.animate().cancel();host.detach(p);}pieces.clear();picker=null;pickerKind=0;}
}
