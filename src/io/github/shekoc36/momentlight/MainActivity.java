package io.github.shekoc36.momentlight;

import android.Manifest;
import android.app.Activity;
import android.app.Dialog;
import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.StatusBarManager;
import android.app.TimePickerDialog;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.Icon;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Comparator;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;

/** The paper capsule collection and preferences, backed by the existing local database. */
public class MainActivity extends Activity {
    private Store store;
    private LinearLayout content;
    private ScrollView scroll;
    private boolean settings;
    private String categoryFilter="",statusFilter="pending",kindFilter="action";
    private static int startedActivities;
    private boolean countedVisible;
    private long handledReminderId;
    private Boolean lastNotificationAccess;
    private CapsuleEditor capsuleEditor;
    private String shownPage;
    private LinearLayout warehouseResults;
    private boolean enableBubbleAfterPermission;
    private int restoreScroll;
    private int categoryScrollX;
    private String renderedState="";
    private final List<Dialog> capsuleDialogs=new ArrayList<>();
    private boolean selecting,selectionBackRegistered;
    private final LinkedHashSet<Long> selectedIds=new LinkedHashSet<>();
    private final List<Long> visibleIds=new ArrayList<>();
    private android.window.OnBackInvokedCallback selectionBack;
    private final android.database.ContentObserver progressObserver=new android.database.ContentObserver(new android.os.Handler(android.os.Looper.getMainLooper())){
        @Override public void onChange(boolean self){
            if(store==null||isFinishing()||isDestroyed())return;
            for(Dialog d:new ArrayList<>(capsuleDialogs))d.dismiss();
            refreshIfChanged();
        }
    };

    @Override public void onCreate(Bundle state){
        setTheme(Ui.dark(this)?android.R.style.Theme_Material_NoActionBar:android.R.style.Theme_Material_Light_NoActionBar);
        super.onCreate(state);store=new Store(this);
        getContentResolver().registerContentObserver(ProgressBridge.URI,true,progressObserver);
        if(Build.VERSION.SDK_INT>=33)selectionBack=this::finishSelection;
        if(state!=null){settings=state.getBoolean("settings");categoryFilter=state.getString("category","");statusFilter=state.getString("status","pending");kindFilter="inspiration".equals(state.getString("kind"))?"inspiration":"action";restoreScroll=state.getInt("scroll");enableBubbleAfterPermission=state.getBoolean("enableBubble");handledReminderId=state.getLong("handledReminderId");}
        if(!"pending".equals(statusFilter)&&!"doing".equals(statusFilter)&&!"done".equals(statusFilter))statusFilter="pending";
        if(state!=null){
            categoryScrollX=state.getInt("category_scroll");
            if(!settings){
                selecting=state.getBoolean("selecting");
                long[] saved=state.getLongArray("selectedIds");
                if(saved!=null)for(long id:saved)if(id>0)selectedIds.add(id);
            }
        }
        if(Build.VERSION.SDK_INT>=30)getWindow().setDecorFitsSystemWindows(false);
        show(restoreScroll);
        boolean reminderEntry=consumeReminderIntent(getIntent(),state==null);
        LaunchMotion.play(this,state==null&&!reminderEntry);
        Bundle draft=state==null?null:state.getBundle("capsule_edit");
        if(draft!=null&&!reminderEntry)content.post(()->{
            if(!isFinishing()&&!isDestroyed())showEditor(draft.getLong("id"),draft);
        });
    }
    @Override protected void onNewIntent(Intent intent){super.onNewIntent(intent);setIntent(intent);consumeReminderIntent(intent,true);}
    @Override protected void onStart(){super.onStart();if(!countedVisible){countedVisible=true;startedActivities++;}ReminderReceiver.setAppVisible(startedActivities>0);}
    @Override protected void onStop(){if(countedVisible){countedVisible=false;startedActivities=Math.max(0,startedActivities-1);}ReminderReceiver.setAppVisible(startedActivities>0);super.onStop();}
    @Override public void onResume(){super.onResume();if(store==null)return;if(enableBubbleAfterPermission&&Settings.canDrawOverlays(this)){enableBubbleAfterPermission=false;startBubble();}refreshReminderAccess();refreshIfChanged();}
    // TYPE_APPLICATION_OVERLAY can cover this Activity without pausing it. Refresh on focus return.
    @Override public void onWindowFocusChanged(boolean focused){super.onWindowFocusChanged(focused);if(focused&&store!=null&&!isFinishing()&&!isDestroyed())refreshIfChanged();}
    @Override protected void onSaveInstanceState(Bundle out){
        super.onSaveInstanceState(out);
        out.putBoolean("settings",settings);
        out.putString("category",categoryFilter);
        out.putString("status",statusFilter);
        out.putString("kind",kindFilter);
        out.putLong("handledReminderId",handledReminderId);
        out.putInt("scroll",scroll==null?0:scroll.getScrollY());
        out.putInt("category_scroll",categoryScrollX);
        out.putBoolean("enableBubble",enableBubbleAfterPermission);
        out.putBoolean("selecting",selecting);
        long[] ids=new long[selectedIds.size()];
        int i=0;
        for(long id:selectedIds)ids[i++]=id;
        out.putLongArray("selectedIds",ids);
        if(capsuleEditor!=null&&capsuleEditor.form.dialog.isShowing()){
            out.putBundle("capsule_edit",capsuleEditor.snapshot());
        }
    }
    @Override public void onBackPressed(){if(selecting&&!settings)finishSelection();else super.onBackPressed();}
    @Override public void onRequestPermissionsResult(int request,String[] permissions,int[] grants){super.onRequestPermissionsResult(request,permissions,grants);refreshReminderAccess();show(scroll==null?0:scroll.getScrollY());}
    @Override protected void onDestroy(){getContentResolver().unregisterContentObserver(progressObserver);if(Build.VERSION.SDK_INT>=33&&selectionBackRegistered)getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(selectionBack);for(Dialog dialog:new ArrayList<>(capsuleDialogs))dialog.dismiss();if(store!=null)store.close();super.onDestroy();}

    private boolean consumeReminderIntent(Intent intent,boolean freshEntry){
        if(intent==null||!intent.hasExtra("capsule_id"))return false;
        long id=intent.getLongExtra("capsule_id",0);String requestedKind="inspiration".equals(intent.getStringExtra("kind"))?"inspiration":"action";
        intent.removeExtra("capsule_id");intent.removeExtra("kind");
        if(!freshEntry&&handledReminderId==id)return true;handledReminderId=id;
        for(Dialog dialog:new ArrayList<>(capsuleDialogs))dialog.dismiss();
        Store.Capsule note=id>0?store.get(id):null;settings=false;selecting=false;selectedIds.clear();categoryFilter="";kindFilter=note==null?requestedKind:"inspiration".equals(note.kind)?"inspiration":"action";
        categoryScrollX=0;
        if(note!=null&&!"inspiration".equals(note.kind))statusFilter="done".equals(note.status)?"done":"doing".equals(note.status)?"doing":"pending";
        show(0);content.post(()->{if(isFinishing()||isDestroyed()||handledReminderId!=id)return;if(id>0&&store.get(id)!=null)showDetails(id);else toast("这颗胶囊已不在仓库里。");});return true;
    }

    private int dp(float n){return Ui.dp(this,n);}
    private TextView label(String text,int size,boolean bold){TextView t=Ui.text(this,text,size,bold);t.setIncludeFontPadding(false);return t;}
    private TextView muted(String text,int size){TextView t=label(text,size,false);t.setTextColor(Ui.muted(this));return t;}
    private LinearLayout column(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);return l;}
    private LinearLayout row(){LinearLayout l=new LinearLayout(this);l.setGravity(Gravity.CENTER_VERTICAL);return l;}
    private LinearLayout.LayoutParams lp(int w,int h){return new LinearLayout.LayoutParams(w<0?w:dp(w),h<0?h:dp(h));}
    private void gap(LinearLayout parent,int height){parent.addView(new View(this),lp(1,height));}
    private GradientDrawable outline(int color,int radius,boolean border){GradientDrawable d=Ui.shape(color,dp(radius),0);if(border)d.setStroke(dp(1),Ui.ink(this));return d;}
    private String currentState(){
        StringBuilder state=new StringBuilder().append(Ui.dark(this)).append('|').append(BubbleService.isRunning()).append('|').append(Settings.canDrawOverlays(this)).append('|').append(HolidayCalendar.permitted(this)).append('|').append(notificationsEnabled());
        state.append('|').append(ProgressBridge.enabled(this));
        if(ProgressBridge.enabled(this))try(Cursor links=store.getReadableDatabase().rawQuery("SELECT capsule_id,revision FROM capsule_links WHERE task_id!='' ORDER BY capsule_id",null)){while(links.moveToNext())state.append('|').append(links.getLong(0)).append('@').append(links.getLong(1));}
        state.append('|').append(ReminderPrefs.fingerprint(this)).append('|').append(TimePresets.fingerprint(this)).append('|').append(ThemePrefs.mode(this)).append('|').append(FeaturePrefs.fingerprint(this));
        state.append('|').append(ReminderFrequency.mode(this,"action")).append('|').append(ReminderFrequency.mode(this,"inspiration")).append('|').append(ReminderFrequency.inspirationEnabled(this));
        for(String name:store.categories())state.append('|').append(name);
        try(Cursor rows=store.all("")){while(rows.moveToNext()){Store.Capsule n=Store.read(rows);state.append('|').append(n.id).append(':').append(n.kind).append(':').append(n.status).append(':').append(n.due).append(':').append(n.firstPending).append(':').append(n.lastNotified).append(':').append(n.category).append(':').append(n.body.hashCode());}}
        return state.toString();
    }
    private void refreshIfChanged(){if(!currentState().equals(renderedState))show(scroll==null?restoreScroll:scroll.getScrollY());}
    private void refreshReminderAccess(){
        boolean allowed=notificationsEnabled();
        if(lastNotificationAccess==null||lastNotificationAccess!=allowed){
            try{ReminderReceiver.reschedulePending(this);lastNotificationAccess=allowed;}
            catch(RuntimeException error){android.util.Log.e("CapsuleReminders","Unable to restore reminders after permission change",error);}
        }
    }

    private void show(int y){
        String page=settings?"settings":kindFilter+"/"+statusFilter+"/"+categoryFilter;
        boolean changed=shownPage!=null&&!shownPage.equals(page);
        boolean animateResults=changed&&!settings&&!"settings".equals(shownPage);
        shownPage=page;
        warehouseResults=null;
        getWindow().setStatusBarColor(Ui.bg(this));getWindow().setNavigationBarColor(Ui.bg(this));
        if(Build.VERSION.SDK_INT>=29)getWindow().setNavigationBarContrastEnforced(false);
        LinearLayout shell=column();shell.setBackgroundColor(Ui.bg(this));
        if(Build.VERSION.SDK_INT>=30)shell.setOnApplyWindowInsetsListener((v,insets)->{android.graphics.Insets bars=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());v.setPadding(bars.left,bars.top,bars.right,bars.bottom);return insets;});
        scroll=new ScrollView(this);scroll.setFillViewport(true);scroll.setVerticalScrollBarEnabled(false);scroll.setClipToPadding(false);content=column();content.setPadding(dp(24),dp(23),dp(24),dp(26));scroll.addView(content,new ScrollView.LayoutParams(-1,-2));shell.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        if(settings)settingsPage();else warehouse();bottomNavigation(shell);setContentView(shell);shell.requestApplyInsets();renderedState=currentState();ScrollView target=scroll;target.post(()->{if(scroll==target)target.scrollTo(0,y);});
        if(changed)UiMotion.reveal(animateResults?warehouseResults:content,8,190);
        if(Build.VERSION.SDK_INT>=33){boolean needed=selecting&&!settings;if(needed&&!selectionBackRegistered)getOnBackInvokedDispatcher().registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT,selectionBack);else if(!needed&&selectionBackRegistered)getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(selectionBack);selectionBackRegistered=needed;}
        shell.post(()->{
            if(isFinishing()||isDestroyed())return;
            if(Build.VERSION.SDK_INT>=30){WindowInsetsController c=shell.getWindowInsetsController();if(c!=null)c.setSystemBarsAppearance(Ui.dark(this)?0:WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS|WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS|WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);}
            else getWindow().getDecorView().setSystemUiVisibility(Ui.dark(this)?0:View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        });
    }
    private void header(String eyebrow,String title,String subtitle){
        LinearLayout head=row();head.setGravity(Gravity.TOP);LinearLayout titles=column();TextView small=muted(eyebrow,9);small.setLetterSpacing(.16f);titles.addView(small);gap(titles,8);titles.addView(label(title,28,true));gap(titles,10);titles.addView(muted(subtitle,12));head.addView(titles,new LinearLayout.LayoutParams(0,-2,1));
        CapsuleGlyph glyph=new CapsuleGlyph(this);glyph.setRotation(-32);glyph.setContentDescription("灵感胶囊");LinearLayout.LayoutParams gp=lp(32,21);gp.topMargin=dp(24);gp.leftMargin=dp(10);head.addView(glyph,gp);content.addView(head);gap(content,26);
    }
    private List<Store.Capsule> allNotes(){List<Store.Capsule> notes=new ArrayList<>();try(Cursor c=store.all("")){while(c.moveToNext())notes.add(Store.read(c));}return notes;}
    private boolean inspiration(){return "inspiration".equals(kindFilter);}
    private boolean matchesFilters(Store.Capsule note){return kindFilter.equals(note.kind)&&(inspiration()||statusFilter.equals(note.status))&&(categoryFilter.isEmpty()||categoryFilter.equals(note.category));}
    private void warehouse(){
        LinearLayout heading=row();
        heading.addView(label("胶囊仓库",27,true),new LinearLayout.LayoutParams(0,-2,1));
        CapsuleGlyph glyph=new CapsuleGlyph(this);
        glyph.setRotation(-32);
        heading.addView(glyph,lp(30,24));
        content.addView(heading,lp(-1,42));
        gap(content,14);

        LinearLayout kinds=row();
        kinds.setPadding(dp(4),dp(3),dp(4),dp(3));
        kinds.setBackground(Ui.shape(Ui.dark(this)?0xff34372e:0xfff1eee4,dp(21),0));
        kindTab(kinds,"行动胶囊","action");
        kindTab(kinds,"灵感收藏","inspiration");
        content.addView(kinds,lp(-1,44));
        gap(content,6);
        List<Store.Capsule> all=new ArrayList<>();int pending=0,doing=0,done=0;
        for(Store.Capsule n:allNotes())if(kindFilter.equals(n.kind)){all.add(n);if("pending".equals(n.status))pending++;else if("doing".equals(n.status))doing++;else if("done".equals(n.status))done++;}
        if(!inspiration()){
            LinearLayout tabs=row();
            statusTab(tabs,"待完成",pending,"pending");
            statusTab(tabs,"进行中",doing,"doing");
            statusTab(tabs,"已完成",done,"done");
            content.addView(tabs,lp(-1,46));
            divider(content,0);
            gap(content,4);
        }
        addCategoryFilters(all);
        List<Store.Capsule> visible=new ArrayList<>();for(Store.Capsule n:all)if(matchesFilters(n))visible.add(n);
        visible.sort(!inspiration()&&"pending".equals(statusFilter)?Comparator.comparingLong((Store.Capsule n)->n.firstPending?n.due:Long.MAX_VALUE).thenComparing(Comparator.comparingLong((Store.Capsule n)->n.created).reversed()):Comparator.comparingLong((Store.Capsule n)->n.created).reversed());
        visibleIds.clear();for(Store.Capsule note:visible)visibleIds.add(note.id);selectedIds.retainAll(visibleIds);
        LinearLayout caption=row();
        String captionValue=visible.size()+(inspiration()?" 条收藏":" 颗胶囊");
        TextView captionText=muted(selecting?"已选 "+selectedIds.size()+" 颗":captionValue,11);captionText.setSingleLine();captionText.setEllipsize(TextUtils.TruncateAt.END);caption.addView(captionText,new LinearLayout.LayoutParams(0,-2,1));
        if(selecting){
            boolean allSelected=!visibleIds.isEmpty()&&selectedIds.containsAll(visibleIds);TextView allButton=muted(allSelected?"取消全选":"全选当前",12);allButton.setGravity(Gravity.CENTER);allButton.setContentDescription(allSelected?"取消全部选中":"全选当前筛选结果");allButton.setEnabled(!visibleIds.isEmpty());caption.addView(allButton,lp(84,44));allButton.setOnClickListener(v->{if(selectedIds.containsAll(visibleIds))selectedIds.clear();else selectedIds.addAll(visibleIds);show(scroll.getScrollY());});
            TextView cancel=muted("取消",12);cancel.setGravity(Gravity.CENTER);caption.addView(cancel,lp(44,44));cancel.setOnClickListener(v->finishSelection());
        }else{
            TextView manage=label("管理",12,false);manage.setGravity(Gravity.CENTER);manage.setEnabled(!visibleIds.isEmpty());manage.setAlpha(visibleIds.isEmpty()?.4f:1);manage.setContentDescription("管理胶囊，进入多选");caption.addView(manage,lp(52,44));manage.setOnClickListener(v->startSelection(-1));
        }
        content.addView(caption);
        warehouseResults=column();
        content.addView(warehouseResults,lp(-1,-2));
        if(visible.isEmpty()){emptyState();return;}
        for(int i=0;i<visible.size();i++)card(visible.get(i),i==0&&(inspiration()||"pending".equals(statusFilter)));
    }

    private int selectedLabelColor(){
        return Ui.dark(this)?0xffffe38a:0xff584617;
    }

    private int selectedLabelSurface(){
        return Ui.dark(this)?0xff48432f:0xffffedb4;
    }

    private void kindTab(LinearLayout parent,String title,String kind){
        boolean selected=kindFilter.equals(kind);
        TextView tab=label(title,13,selected);
        tab.setGravity(Gravity.CENTER);
        tab.setSingleLine(true);
        tab.setEllipsize(TextUtils.TruncateAt.END);
        tab.setBackground(Ui.shape(selected?selectedLabelSurface():Color.TRANSPARENT,dp(18),0));
        tab.setTextColor(selected?selectedLabelColor():Ui.muted(this));
        tab.setSelected(selected);
        tab.setFocusable(true);
        parent.addView(tab,new LinearLayout.LayoutParams(0,-1,1));
        tab.setOnClickListener(v->{
            if(kindFilter.equals(kind))return;
            kindFilter=kind;
            selectedIds.clear();
            categoryFilter="";
            categoryScrollX=0;
            show(0);
        });
    }
    private void statusTab(LinearLayout tabs,String text,int count,String value){
        boolean selected=statusFilter.equals(value);
        FrameLayout tab=new FrameLayout(this);
        TextView name=label("",13,selected);
        android.text.SpannableString title=new android.text.SpannableString(text+"  "+count);
        int countStart=text.length()+2;
        title.setSpan(new android.text.style.RelativeSizeSpan(.82f),countStart,title.length(),0);
        title.setSpan(new android.text.style.ForegroundColorSpan(Ui.muted(this)),countStart,title.length(),0);
        name.setText(title);
        name.setGravity(Gravity.CENTER);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        name.setTextColor(selected?Ui.ink(this):Ui.muted(this));
        tab.addView(name,new FrameLayout.LayoutParams(-1,-1));
        if(selected){
            View underline=new View(this);
            underline.setBackground(Ui.shape(selectedLabelColor(),dp(2),0));
            tab.addView(underline,new FrameLayout.LayoutParams(dp(22),dp(2),Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL));
        }
        tabs.addView(tab,new LinearLayout.LayoutParams(0,-1,1));
        tab.setContentDescription(text+"，"+count+"颗");
        tab.setSelected(selected);
        tab.setFocusable(true);
        tab.setOnClickListener(v->{
            if(statusFilter.equals(value))return;
            selectedIds.clear();
            statusFilter=value;
            show(0);
        });
    }

    private void addCategoryFilters(List<Store.Capsule> all){
        HorizontalScrollView filters=new HorizontalScrollView(this);
        filters.setHorizontalScrollBarEnabled(false);
        filters.setHorizontalFadingEdgeEnabled(true);
        filters.setFadingEdgeLength(dp(10));
        filters.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        LinearLayout filterRow=row();
        TextView allChip=categoryChip(filterRow,"全部","");
        TextView selectedChip=categoryFilter.isEmpty()?allChip:null;
        LinkedHashSet<String> names=new LinkedHashSet<>(store.categories());
        for(Store.Capsule note:all)names.add(note.category);
        for(String name:names){
            TextView chip=categoryChip(filterRow,name,name);
            if(categoryFilter.equals(name))selectedChip=chip;
        }
        filters.addView(filterRow,new HorizontalScrollView.LayoutParams(-2,-1));
        content.addView(filters,lp(-1,44));
        int previousX=categoryScrollX;
        TextView activeChip=selectedChip;
        filters.post(()->{
            if(!filters.isAttachedToWindow())return;
            int scrollPosition=previousX;
            if(activeChip!=null){
                int margin=dp(8);
                int latestStart=activeChip.getLeft()-margin;
                int earliestStart=activeChip.getRight()+margin-filters.getWidth();
                scrollPosition=Math.max(earliestStart,Math.min(latestStart,scrollPosition));
            }
            filters.scrollTo(scrollPosition,0);
            categoryScrollX=filters.getScrollX();
            filters.setOnScrollChangeListener((view,x,y,oldX,oldY)->categoryScrollX=x);
        });
    }

    private TextView categoryChip(LinearLayout parent,String text,String value){
        boolean selected=categoryFilter.equals(value);
        TextView chip=label(text,12,selected);
        chip.setGravity(Gravity.CENTER);
        chip.setSingleLine(true);
        chip.setEllipsize(TextUtils.TruncateAt.END);
        chip.setMaxWidth(dp(160));
        chip.setPadding(dp(11),0,dp(11),0);
        chip.setTextColor(selected?selectedLabelColor():Ui.muted(this));
        if(selected){
            chip.setBackground(new android.graphics.drawable.InsetDrawable(
                    Ui.shape(selectedLabelSurface(),dp(14),0),0,dp(7),0,dp(7)));
        }
        LinearLayout.LayoutParams params=lp(-2,44);
        params.rightMargin=dp(3);
        parent.addView(chip,params);
        chip.setSelected(selected);
        chip.setFocusable(true);
        chip.setOnClickListener(v->{
            if(categoryFilter.equals(value))return;
            selectedIds.clear();
            categoryFilter=value;
            show(0);
        });
        return chip;
    }
    private void card(Store.Capsule note,boolean featured){
        FrameLayout wrap=new FrameLayout(this);
        LinearLayout box=column();
        box.setPadding(dp(17),dp(featured?23:15),dp(17),dp(15));
        box.setBackground(Ui.paper(this,featured));
        FrameLayout.LayoutParams paperParams=new FrameLayout.LayoutParams(-1,-2);
        paperParams.topMargin=dp(featured?3:0);
        wrap.addView(box,paperParams);
        LinearLayout cat=row();
        View dot=new View(this);
        dot.setBackground(Ui.shape(featured?Ui.accent():Ui.line(this),dp(3),0));
        cat.addView(dot,lp(5,5));
        TextView catLabel=muted(note.category,12);
        catLabel.setSingleLine(true);
        catLabel.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(0,-2,1);
        cp.leftMargin=dp(7);
        cat.addView(catLabel,cp);
        if(selecting){
            cat.addView(new SelectionMark(selectedIds.contains(note.id)),lp(28,28));
        }
        box.addView(cat);
        gap(box,9);
        TextView body=label(note.body,16,false);
        body.setLineSpacing(dp(3),1.12f);
        body.setMaxLines(4);
        body.setEllipsize(TextUtils.TruncateAt.END);
        if("action".equals(note.kind)&&"done".equals(note.status)){
            body.setTextColor(Ui.muted(this));
            body.setPaintFlags(body.getPaintFlags()|Paint.STRIKE_THRU_TEXT_FLAG);
        }
        box.addView(body);
        gap(box,11);
        box.addView(new DashedRule(),lp(-1,1));
        gap(box,9);
        String recorded="记录于 "+formatTimestamp(note.created);
        String appointment="pending".equals(note.status)&&note.firstPending?briefStatus(note):"";
        LinearLayout foot=row();
        LineIcon clock=new LineIcon(this,"clock");
        clock.setColor(Ui.muted(this));
        foot.addView(clock,lp(13,13));

        LinearLayout metadata=column();
        metadata.addView(label(recorded,11,false));
        if(ProgressBridge.linked(this,store,note.id)){
            gap(metadata,4);metadata.addView(muted("done".equals(note.status)?"无限进步 · 已完成":"无限进步中",11));
        }
        if(!appointment.isEmpty()){
            gap(metadata,4);
            metadata.addView(muted(appointment,11));
        }
        LinearLayout.LayoutParams metadataParams=new LinearLayout.LayoutParams(0,-2,1);
        metadataParams.leftMargin=dp(6);
        metadataParams.rightMargin=dp(8);
        foot.addView(metadata,metadataParams);
        if(!selecting){
            LineIcon arrow=new LineIcon(this,"chevron");
            arrow.setRotation(-90);
            arrow.setColor(Ui.muted(this));
            foot.addView(arrow,lp(16,16));
        }
        box.addView(foot);

        box.setFocusable(true);
        box.setSelected(selecting&&selectedIds.contains(note.id));
        String selection=selecting?(selectedIds.contains(note.id)?"已选，":"未选，"):"";
        box.setContentDescription(selection+note.category+"，"+note.body+"，"+recorded
                +(appointment.isEmpty()?"":"，"+appointment)
                +(selecting?"。点按切换选中":"。查看详情，长按进入多选"));
        box.setAccessibilityDelegate(new View.AccessibilityDelegate(){
            @Override public void onInitializeAccessibilityNodeInfo(View host,AccessibilityNodeInfo info){
                super.onInitializeAccessibilityNodeInfo(host,info);
                if(selecting){
                    info.setClassName("android.widget.CheckBox");
                    info.setCheckable(true);
                    info.setChecked(selectedIds.contains(note.id));
                }
            }
        });
        box.setOnClickListener(v->{
            if(selecting){
                if(!selectedIds.remove(note.id))selectedIds.add(note.id);
                show(scroll.getScrollY());
            }else showDetails(note.id);
        });
        box.setOnLongClickListener(v->{startSelection(note.id);return true;});
        LinearLayout.LayoutParams cardParams=lp(-1,-2);
        cardParams.bottomMargin=dp(12);
        warehouseResults.addView(wrap,cardParams);
    }

    private String formatTimestamp(long timestamp){
        return new SimpleDateFormat("yyyy/MM/dd HH:mm",Locale.getDefault()).format(new Date(timestamp));
    }

    private String briefStatus(Store.Capsule note){
        if("done".equals(note.status))return "已完成";
        if("doing".equals(note.status))return ProgressBridge.linked(this,store,note.id)?"无限进步中":"进行中";
        if(!note.firstPending)return "等待合适的时刻";
        return "提醒于 "+new SimpleDateFormat("M月d日 HH:mm",Locale.getDefault()).format(new Date(note.due));
    }
    private String detailStatus(Store.Capsule note){if(ProgressBridge.linked(this,store,note.id))return "done".equals(note.status)?"无限进步 · 任务已完成。":"无限进步中 · 提醒交给无限进步，完成后会同步回来。";if("done".equals(note.status))return "这颗胶囊已经完成。";if("doing".equals(note.status))return "进行中 · 按自己的节奏慢慢来。";if(note.firstPending)return "约定提醒 · "+new SimpleDateFormat("M月d日 HH:mm",Locale.getDefault()).format(new Date(note.due));return note.lastNotified>0?"等待下次合适的时刻，再想起它。":"随机掉落 · 等一个合适的时刻。";}
    private void emptyState(){
        LinearLayout empty=column();empty.setGravity(Gravity.CENTER);empty.setPadding(0,dp(50),0,dp(50));CapsuleGlyph glyph=new CapsuleGlyph(this);glyph.setRotation(-23);empty.addView(glyph,lp(68,37));gap(empty,25);
        String titleText=!categoryFilter.isEmpty()?"这个分类还很安静。":inspiration()?"留住一闪而过的好念头":"pending".equals(statusFilter)?"等下一个念头来敲门":"doing".equals(statusFilter)?"下一件小期待，等你开启":"把小期待，一件件兑现。";
        TextView title=label(titleText,16,false);title.setGravity(Gravity.CENTER);empty.addView(title,lp(-1,-2));gap(empty,12);
        String hintText=inspiration()?"点下方 ＋，收藏金句、构思和此刻的感悟。":"doing".equals(statusFilter)?"在待完成的胶囊里点「执行」，就从这里开始。":"点下方 ＋，留一颗胶囊给未来。";
        TextView hint=muted(hintText,12);hint.setGravity(Gravity.CENTER);hint.setLineSpacing(dp(4),1);empty.addView(hint,lp(-1,-2));warehouseResults.addView(empty,lp(-1,-2));
    }

    private void bottomNavigation(LinearLayout shell){
        if(selecting&&!settings){
            divider(shell,0);LinearLayout bar=row();bar.setPadding(dp(24),dp(12),dp(24),dp(12));TextView remove=Ui.primary(this,"删除所选（"+selectedIds.size()+"）");remove.setEnabled(!selectedIds.isEmpty());remove.setAlpha(selectedIds.isEmpty()?.35f:1);remove.setContentDescription("批量删除所选的 "+selectedIds.size()+" 颗胶囊");remove.setOnClickListener(v->confirmBatchDelete());bar.addView(remove,lp(-1,48));shell.addView(bar,lp(-1,73));return;
        }
        divider(shell,0);LinearLayout bar=row();bar.setGravity(Gravity.CENTER);bar.setPadding(dp(23),dp(7),dp(23),dp(7));bar.setBackgroundColor(Ui.bg(this));navigationItem(bar,"capsule","仓库",!settings,()->{settings=false;show(0);});
        FrameLayout createSlot=new FrameLayout(this);bar.addView(createSlot,new LinearLayout.LayoutParams(0,dp(58),1));FrameLayout create=new FrameLayout(this);GradientDrawable yellow=Ui.shape(Ui.accent(),dp(25),0);yellow.setStroke(dp(1),0xff242421);create.setBackground(yellow);create.setRotation(-5);createSlot.addView(create,new FrameLayout.LayoutParams(dp(55),dp(43),Gravity.CENTER));LineIcon plus=new LineIcon(this,"plus");plus.setColor(0xff242421);create.addView(plus,new FrameLayout.LayoutParams(dp(20),dp(20),Gravity.CENTER));create.setContentDescription(inspiration()?"新建灵感收藏":"新建行动胶囊");create.setFocusable(true);create.setOnClickListener(v->startActivity(new Intent(this,CaptureActivity.class).putExtra("kind",kindFilter)));
        navigationItem(bar,"sliders","设置",settings,()->{settings=true;show(0);});shell.addView(bar,lp(-1,73));
    }
    private void navigationItem(LinearLayout bar,String iconName,String name,boolean active,Runnable action){LinearLayout item=column();item.setGravity(Gravity.CENTER);LineIcon icon=new LineIcon(this,iconName);icon.setColor(active?Ui.ink(this):Ui.muted(this));item.addView(icon,lp(20,20));gap(item,5);TextView nameView=label(name,10,active);nameView.setGravity(Gravity.CENTER);nameView.setTextColor(active?Ui.ink(this):Ui.muted(this));item.addView(nameView,lp(-2,-2));bar.addView(item,new LinearLayout.LayoutParams(0,dp(58),1));item.setSelected(active);item.setContentDescription(name);item.setFocusable(true);item.setOnClickListener(v->action.run());}

    private void startSelection(long id){if(!selecting)selectedIds.clear();selecting=true;if(id>0&&visibleIds.contains(id))selectedIds.add(id);show(scroll.getScrollY());}
    private void finishSelection(){selecting=false;selectedIds.clear();if(store!=null&&!isFinishing()&&!isDestroyed())show(scroll==null?0:scroll.getScrollY());}
    private void confirmBatchDelete(){
        selectedIds.retainAll(visibleIds);
        List<Long> surviving=new ArrayList<>();for(long id:selectedIds){Store.Capsule note=store.get(id);if(note!=null&&matchesFilters(note))surviving.add(id);}
        selectedIds.retainAll(surviving);
        if(surviving.isEmpty()){show(scroll.getScrollY());toast("先选几颗胶囊。");return;}
        final long[] ids=new long[surviving.size()];for(int i=0;i<ids.length;i++)ids[i]=surviving.get(i);
        PreferenceForm form=new PreferenceForm("删除这 "+ids.length+" 颗胶囊？");
        TextView summary=label("已选 "+ids.length+" 颗",16,true);form.body.addView(summary,lp(-1,-2));gap(form.body,14);
        TextView message=muted("仅删除当前筛选中选中的胶囊。\n删除后无法恢复，对应的通知和后续提醒也会取消。",12);message.setLineSpacing(dp(4),1.1f);form.body.addView(message,lp(-1,-2));
        final boolean[] removing={false};form.actions("确认删除",()->{
            if(removing[0])return;removing[0]=true;
            try{int removed=ReminderReceiver.deleteCapsules(this,ids);form.dialog.dismiss();selecting=false;selectedIds.clear();show(scroll.getScrollY());toast(removed>0?"已删除 "+removed+" 颗胶囊，提醒已取消。":"所选胶囊已被删除。");}
            catch(RuntimeException error){removing[0]=false;android.util.Log.e("CapsuleDelete","Unable to batch delete capsules",error);toast("暂时无法删除，所选胶囊已保留，请重试。");}
        });form.show();
    }
    private final class SelectionMark extends View {
        private final boolean checked;private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        SelectionMark(boolean value){super(MainActivity.this);checked=value;setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);}
        @Override protected void onDraw(Canvas canvas){float centerX=getWidth()/2f,centerY=getHeight()/2f,radius=dp(10);paint.setStyle(Paint.Style.FILL);paint.setColor(checked?Ui.accent():Ui.card(MainActivity.this));canvas.drawCircle(centerX,centerY,radius,paint);paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(dp(1));paint.setColor(checked?Ui.ink(MainActivity.this):Ui.line(MainActivity.this));canvas.drawCircle(centerX,centerY,radius,paint);if(checked){paint.setColor(0xff242421);paint.setStrokeWidth(dp(1.7f));paint.setStrokeCap(Paint.Cap.ROUND);paint.setStrokeJoin(Paint.Join.ROUND);android.graphics.Path check=new android.graphics.Path();check.moveTo(centerX-dp(4),centerY);check.lineTo(centerX-dp(1),centerY+dp(3));check.lineTo(centerX+dp(4.5f),centerY-dp(3.5f));canvas.drawPath(check,paint);}}
    }

    private void showDetails(long id){
        Store.Capsule note=store.get(id);if(note==null)return;
        Dialog dialog=new Dialog(this,Ui.dark(this)?android.R.style.Theme_Material_NoActionBar:android.R.style.Theme_Material_Light_NoActionBar);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout sheet=column();sheet.setPadding(dp(25),dp(12),dp(25),dp(27));
        View handle=new View(this);handle.setBackground(Ui.shape(Ui.line(this),dp(3),0));
        LinearLayout.LayoutParams hp=lp(30,3);hp.gravity=Gravity.CENTER_HORIZONTAL;sheet.addView(handle,hp);gap(sheet,15);

        boolean savedInspiration="inspiration".equals(note.kind);
        LinearLayout heading=row();TextView category=muted(note.category+(savedInspiration?" / 一闪而过的灵感":" / 一颗小小的期待"),11);
        category.setSingleLine();category.setEllipsize(TextUtils.TruncateAt.END);
        heading.addView(category,new LinearLayout.LayoutParams(0,-2,1));
        TextView edit=label("编辑",12,true);
        edit.setGravity(Gravity.CENTER);
        edit.setFocusable(true);
        edit.setContentDescription("编辑胶囊");
        edit.setOnClickListener(v->{dialog.dismiss();showEditor(id,null);});
        heading.addView(edit,lp(48,44));
        TrashButton delete=new TrashButton();delete.setContentDescription("删除胶囊");
        delete.setTooltipText("删除胶囊");delete.setOnClickListener(v->confirmDelete(id,dialog));heading.addView(delete,lp(44,44));
        TextView close=muted("关闭",12);close.setGravity(Gravity.CENTER);close.setFocusable(true);
        close.setContentDescription("关闭胶囊详情");heading.addView(close,lp(44,44));close.setOnClickListener(v->dialog.dismiss());
        sheet.addView(heading);gap(sheet,12);

        TextView body=label(note.body,19,false);body.setTextIsSelectable(true);body.setLineSpacing(dp(4),1.15f);
        sheet.addView(body,lp(-1,-2));gap(sheet,21);sheet.addView(new DashedRule(),lp(-1,1));gap(sheet,16);
        sheet.addView(muted("记录于 "+formatTimestamp(note.created),11));
        gap(sheet,8);
        sheet.addView(muted(detailStatus(note),11));
        gap(sheet,24);
        boolean linked=ProgressBridge.linked(this,store,id);
        if(linked){
            TextView open=Ui.primary(this,"查看无限进步任务");sheet.addView(open,lp(-1,48));
            open.setOnClickListener(v->openProgress(id,dialog));
        }else if(savedInspiration){
            TextView keep=Ui.primary(this,"收好");keep.setTextSize(13);sheet.addView(keep,lp(-1,48));keep.setOnClickListener(v->dialog.dismiss());
        }else if("pending".equals(note.status)){
            LinearLayout actions=row();
            TextView execute=Ui.button(this,"执行");
            TextView done=Ui.primary(this,"完成");
            LinearLayout.LayoutParams actionSize=new LinearLayout.LayoutParams(0,dp(48),1);
            actionSize.rightMargin=dp(10);
            actions.addView(execute,actionSize);
            actions.addView(done,new LinearLayout.LayoutParams(0,dp(48),1));
            sheet.addView(actions);
            TextView later=muted("明天再看",13);
            later.setGravity(Gravity.CENTER);
            later.setFocusable(true);
            sheet.addView(later,lp(-1,48));
            execute.setOnClickListener(v->changeCapsule(dialog,()->ReminderReceiver.executeCapsule(this,id),"doing","这颗期待，开始行动了。"));
            later.setOnClickListener(v->changeCapsule(dialog,()->ReminderReceiver.postponeUntilTomorrow(this,id),"pending","好的，明晚再遇见。"));
            done.setOnClickListener(v->changeCapsule(dialog,()->ReminderReceiver.completeCapsule(this,id),"done","一件小期待，完成了。"));
        }else if("doing".equals(note.status)){
            LinearLayout actions=row();TextView later=Ui.button(this,"稍后继续");later.setTextSize(13);TextView done=Ui.primary(this,"完成");done.setTextSize(13);
            LinearLayout.LayoutParams p=lp(0,48);p.weight=1;p.rightMargin=dp(10);actions.addView(later,p);actions.addView(done,new LinearLayout.LayoutParams(0,dp(48),1));sheet.addView(actions);
            later.setOnClickListener(v->changeCapsule(dialog,()->ReminderReceiver.resumeCapsule(this,id),"pending","已收回待完成，合适的时候再想起。"));
            done.setOnClickListener(v->changeCapsule(dialog,()->ReminderReceiver.completeCapsule(this,id),"done","一件小期待，完成了。"));
        }else{
            TextView finished=muted("已经完成",13);finished.setGravity(Gravity.CENTER);sheet.addView(finished,lp(-1,40));
        }
        if(ProgressBridge.enabled(this)&&!linked&&!savedInspiration&&!"done".equals(note.status)){
            gap(sheet,8);TextView send=Ui.button(this,"转入无限进步");sheet.addView(send,lp(-1,48));
            send.setOnClickListener(v->openProgress(id,dialog));
        }
        CappedDialogScroll viewport=new CappedDialogScroll();viewport.setVerticalScrollBarEnabled(false);viewport.setClipToOutline(true);
        GradientDrawable bg=Ui.shape(Ui.bg(this),0,0);bg.setCornerRadii(new float[]{dp(28),dp(28),dp(28),dp(28),0,0,0,0});viewport.setBackground(bg);
        viewport.addView(sheet,new ScrollView.LayoutParams(-1,-2));
        presentCapsuleDialog(dialog,viewport,-1,Gravity.BOTTOM);
    }
    private void openProgress(long id,Dialog dialog){
        try{ProgressBridge.open(this,store,id);dialog.dismiss();}
        catch(RuntimeException error){toast(error instanceof IllegalStateException?error.getMessage():"暂时无法打开无限进步，请检查是否已安装新版。");}
    }

    private void showEditor(long id,Bundle draft){
        Store.Capsule note=store.get(id);
        if(note==null){toast("这颗胶囊已不在仓库里。");return;}
        capsuleEditor=new CapsuleEditor(note,draft);
        capsuleEditor.form.show();
    }

    private final class CapsuleEditor {
        private final PreferenceForm form=new PreferenceForm("编辑胶囊");
        private final Store.Capsule note;
        private final EditText body;
        private String category;
        private String reminder;
        private long due;
        private TextView reminderSummary;

        CapsuleEditor(Store.Capsule note,Bundle draft){
            this.note=note;
            category=draft==null?note.category:draft.getString("category",note.category);
            boolean canChangeTime="pending".equals(note.status);
            if(draft!=null&&canChangeTime){
                reminder=draft.getString("reminder");
                due=draft.getLong("due");
            }
            form.body.addView(muted("记录于 "+formatTimestamp(note.created),11));
            gap(form.body,15);
            form.body.addView(label("正文",12,true));
            gap(form.body,8);
            body=preferenceInput("写下你想保留的内容",android.text.InputType.TYPE_CLASS_TEXT
                    |android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
                    |android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
            body.setSingleLine(false);
            body.setBackground(Ui.softCard(MainActivity.this));
            body.setPadding(dp(14),dp(10),dp(14),dp(10));
            body.setGravity(Gravity.TOP|Gravity.START);
            body.setMinLines(3);
            body.setMaxLines(6);
            body.setText(draft==null?note.body:draft.getString("body",note.body));
            body.setContentDescription("胶囊正文");
            if(draft!=null)body.setSelection(Math.min(body.length(),Math.max(0,draft.getInt("cursor"))));
            form.body.addView(body,lp(-1,-2));
            gap(form.body,15);
            form.body.addView(label("分类",12,true));
            gap(form.body,8);
            TextView categoryButton=Ui.button(MainActivity.this,category+"  ⌄");
            categoryButton.setOnClickListener(v->pickCategory(categoryButton));
            form.body.addView(categoryButton,lp(-1,-2));
            if(canChangeTime){
                gap(form.body,15);
                form.body.addView(label("提醒时间",12,true));
                gap(form.body,8);
                reminderSummary=Ui.button(MainActivity.this,"");
                reminderSummary.setOnClickListener(v->pickReminder());
                form.body.addView(reminderSummary,lp(-1,-2));
                updateReminderSummary();
            }
            form.actions("保存修改",this::save);
        }

        Bundle snapshot(){
            Bundle out=new Bundle();
            out.putLong("id",note.id);
            out.putString("body",body.getText().toString());
            out.putString("category",category);
            out.putString("reminder",reminder);
            out.putLong("due",due);
            out.putInt("cursor",body.getSelectionStart());
            return out;
        }

        private void pickCategory(TextView button){
            LinkedHashSet<String> names=new LinkedHashSet<>(store.categories());
            names.add(note.category);
            String[] options=names.toArray(new String[0]);
            showEditorPicker(new AlertDialog.Builder(MainActivity.this)
                    .setTitle("选择分类")
                    .setSingleChoiceItems(options,new ArrayList<>(names).indexOf(category),(dialog,index)->{
                        category=options[index];
                        button.setText(category+"  ⌄");
                        dialog.dismiss();
                    })
                    .setNegativeButton("取消",null).create());
        }

        private void pickReminder(){
            int[] builtins=Schedule.PICKER_ORDER;
            List<TimePresets.Preset> presets=TimePresets.list(MainActivity.this);
            List<String> options=new ArrayList<>();
            options.add("保留现有提醒");
            for(int option:builtins)options.add(Schedule.OPTIONS[option]);
            for(TimePresets.Preset preset:presets)options.add(preset.label+" · "+preset.description());
            showEditorPicker(new AlertDialog.Builder(MainActivity.this)
                    .setTitle("选择提醒时间")
                    .setItems(options.toArray(new String[0]),(dialog,index)->{
                        if(index==0){setReminder(null,0);return;}
                        int choice=index-1;
                        if(choice>=builtins.length){
                            TimePresets.Preset preset=presets.get(choice-builtins.length);
                            setReminder(preset.label+" · "+preset.description(),preset.dueFrom(System.currentTimeMillis()));
                            return;
                        }
                        int option=builtins[choice];
                        switch(option){
                            case 2: setReminder(Schedule.OPTIONS[option],0);break;
                            case 3: pickDate();break;
                            case 4:
                            case 5: pickHoliday(option);break;
                            default: setReminder(Schedule.OPTIONS[option],Schedule.due(option,0,0));
                        }
                    }).setNegativeButton("取消",null).create());
        }

        private void pickDate(){
            Calendar date=Calendar.getInstance();
            long current=reminder==null?note.due:due;
            if(current>System.currentTimeMillis())date.setTimeInMillis(current);
            DatePickerDialog picker=new DatePickerDialog(MainActivity.this,(view,year,month,day)->{
                date.set(year,month,day,18,0,0);
                date.set(Calendar.MILLISECOND,0);
                TimePickerDialog timePicker=new TimePickerDialog(MainActivity.this,(clock,hour,minute)->{
                    date.set(Calendar.HOUR_OF_DAY,hour);
                    date.set(Calendar.MINUTE,minute);
                    setReminder("自选日期",date.getTimeInMillis());
                },18,0,true);
                timePicker.setTitle("选择提醒时刻");
                showEditorPicker(timePicker);
            },date.get(Calendar.YEAR),date.get(Calendar.MONTH),date.get(Calendar.DAY_OF_MONTH));
            picker.getDatePicker().setMinDate(System.currentTimeMillis());
            showEditorPicker(picker);
        }

        private void pickHoliday(int option){
            if(!FeaturePrefs.calendarEnabled(MainActivity.this)||!HolidayCalendar.permitted(MainActivity.this)){
                toast("请在设置中开启日历读取并授予权限，或选择自选日期。");
                return;
            }
            List<HolidayCalendar.Event> events=new ArrayList<>();
            List<String> options=new ArrayList<>();
            long now=System.currentTimeMillis();
            for(HolidayCalendar.Event event:HolidayCalendar.upcoming(MainActivity.this)){
                long when=Schedule.dueAt(option,0,event.start,now);
                if(when<=now)continue;
                events.add(event);
                options.add(event.title+" · "+formatTimestamp(when));
            }
            if(events.isEmpty()){toast("还没有可选的节假日，请选择其他时间。");return;}
            showEditorPicker(new AlertDialog.Builder(MainActivity.this)
                    .setTitle(Schedule.OPTIONS[option])
                    .setItems(options.toArray(new String[0]),(dialog,index)->{
                        HolidayCalendar.Event event=events.get(index);
                        setReminder(event.title+(option==5?" · 提前两天":" · 当天"),Schedule.due(option,0,event.start));
                    }).setNegativeButton("取消",null).create());
        }

        private void setReminder(String reminder,long due){
            if(reminder!=null&&!Schedule.OPTIONS[2].equals(reminder)&&due<=System.currentTimeMillis()){
                toast("提醒时间已经过去，请重新选择。");
                return;
            }
            this.reminder=reminder;
            this.due=due;
            updateReminderSummary();
        }

        private void updateReminderSummary(){
            String summary;
            if(reminder==null)summary="保留现有 · "+briefStatus(note);
            else if(Schedule.OPTIONS[2].equals(reminder))summary=reminder;
            else summary=reminder+" · "+formatTimestamp(due);
            reminderSummary.setText(summary+"  ⌄");
        }

        private void save(){
            String text=body.getText().toString().trim();
            if(text.isEmpty()){body.setError("请填写正文");body.requestFocus();return;}
            if(reminder!=null&&!Schedule.OPTIONS[2].equals(reminder)&&due<=System.currentTimeMillis()){
                toast("提醒时间已经过去，请重新选择。");return;
            }
            try{
                if(!ReminderReceiver.editCapsule(MainActivity.this,note.id,text,category,reminder,due)){
                    form.dialog.dismiss();
                    refreshIfChanged();
                    toast("胶囊状态已变化，请重新打开后编辑。");
                    return;
                }
                form.dialog.dismiss();
                if(!categoryFilter.isEmpty()&&!categoryFilter.equals(category)){
                    categoryFilter=category;
                    show(0);
                }else show(scroll.getScrollY());
                toast("修改已保存。");
            }catch(RuntimeException error){
                android.util.Log.e("CapsuleEdit","Unable to save capsule changes",error);
                toast("暂时无法保存，请重试。");
            }
        }
    }

    private void showEditorPicker(Dialog dialog){
        capsuleDialogs.add(dialog);
        dialog.setOnDismissListener(d->capsuleDialogs.remove(dialog));
        dialog.show();
    }

    private void changeCapsule(Dialog dialog,java.util.function.BooleanSupplier change,String nextStatus,String success){
        try{boolean changed=change.getAsBoolean();dialog.dismiss();if(changed){kindFilter="action";statusFilter=nextStatus;selectedIds.clear();}show(0);toast(changed?success:"这颗胶囊的状态已更新。");}
        catch(RuntimeException failure){android.util.Log.e("CapsuleState","Unable to update capsule state",failure);dialog.dismiss();show(scroll.getScrollY());toast("操作暂未完成，请重试。");}
    }

    private void confirmDelete(long id,Dialog detail){
        Store.Capsule note=store.get(id);
        if(note==null){if(detail!=null)detail.dismiss();show(scroll.getScrollY());toast("这颗胶囊已被删除。");return;}
        Dialog confirm=new Dialog(this,Ui.dark(this)?android.R.style.Theme_Material_NoActionBar:android.R.style.Theme_Material_Light_NoActionBar);
        confirm.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout paper=column();paper.setPadding(dp(24),dp(25),dp(24),dp(25));
        TextView title=label("删除这颗胶囊？",20,true);paper.addView(title,lp(-1,-2));gap(paper,19);
        LinearLayout preview=row();preview.setGravity(Gravity.TOP);
        View mark=new View(this);mark.setBackground(Ui.shape(Ui.accent(),dp(2),0));LinearLayout.LayoutParams markLp=lp(3,42);markLp.topMargin=dp(2);markLp.rightMargin=dp(12);preview.addView(mark,markLp);
        LinearLayout words=column();words.addView(muted(note.category,10));gap(words,6);
        int count=note.body.codePointCount(0,note.body.length());int end=note.body.offsetByCodePoints(0,Math.min(count,80));
        TextView excerpt=label(note.body.substring(0,end)+(count>80?"…":""),14,false);excerpt.setMaxLines(3);excerpt.setEllipsize(TextUtils.TruncateAt.END);excerpt.setLineSpacing(dp(3),1.1f);words.addView(excerpt,lp(-1,-2));preview.addView(words,new LinearLayout.LayoutParams(0,-2,1));paper.addView(preview,lp(-1,-2));gap(paper,19);
        TextView explanation=muted("删除后无法恢复。\n这颗胶囊的通知和后续提醒也会取消。",12);explanation.setLineSpacing(dp(4),1.1f);paper.addView(explanation,lp(-1,-2));gap(paper,24);
        LinearLayout actions=row();TextView cancel=Ui.button(this,"取消");cancel.setTextSize(13);TextView remove=Ui.primary(this,"确认删除");remove.setTextSize(13);remove.setContentDescription("确认删除胶囊");
        LinearLayout.LayoutParams cancelLp=lp(0,48);cancelLp.weight=1;cancelLp.rightMargin=dp(10);actions.addView(cancel,cancelLp);actions.addView(remove,new LinearLayout.LayoutParams(0,dp(48),1));paper.addView(actions,lp(-1,-2));
        cancel.setOnClickListener(v->confirm.dismiss());
        remove.setOnClickListener(v->{
            remove.setEnabled(false);
            try{boolean removed=ReminderReceiver.deleteCapsule(this,id);confirm.dismiss();if(detail!=null)detail.dismiss();show(scroll.getScrollY());toast(removed?"胶囊已删除，提醒已取消。":"这颗胶囊已被删除。");}
            catch(RuntimeException error){remove.setEnabled(true);android.util.Log.e("CapsuleDelete","Unable to delete capsule",error);toast("暂时无法删除，请稍后重试。");}
        });
        CappedDialogScroll viewport=new CappedDialogScroll();viewport.setVerticalScrollBarEnabled(false);viewport.setBackground(Ui.paper(this,false));viewport.addView(paper,new ScrollView.LayoutParams(-1,-2));
        int width=Math.min(getResources().getDisplayMetrics().widthPixels-dp(40),dp(360));
        presentCapsuleDialog(confirm,viewport,width,Gravity.CENTER);
    }

    private void presentCapsuleDialog(Dialog dialog,View body,int width,int gravity){
        dialog.setContentView(body);
        dialog.setCanceledOnTouchOutside(true);
        capsuleDialogs.add(dialog);
        dialog.setOnDismissListener(d->{
            capsuleDialogs.remove(dialog);
            if(capsuleEditor!=null&&capsuleEditor.form.dialog==dialog)capsuleEditor=null;
        });
        Window window=dialog.getWindow();
        if(window!=null){
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            WindowManager.LayoutParams p=window.getAttributes();
            p.dimAmount=.22f;
            p.gravity=gravity;
            window.setAttributes(p);
            window.setWindowAnimations(gravity==Gravity.BOTTOM?R.style.CapsuleSheetMotion:R.style.CapsuleDialogMotion);
            window.setNavigationBarColor(Ui.bg(this));
            if(Build.VERSION.SDK_INT>=30)window.setDecorFitsSystemWindows(true);
        }
        dialog.show();if(window!=null)window.setLayout(width,-2);
    }

    /** Scrolls the entire dialog, including actions, when text or a short window needs more room. */
    private final class CappedDialogScroll extends ScrollView {
        CappedDialogScroll(){super(MainActivity.this);setFillViewport(false);setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);}
        @Override protected void onMeasure(int widthSpec,int heightSpec){
            int screen=getResources().getDisplayMetrics().heightPixels;
            android.graphics.Rect visible=new android.graphics.Rect();MainActivity.this.getWindow().getDecorView().getWindowVisibleDisplayFrame(visible);
            if(visible.height()>0)screen=Math.min(screen,visible.height());
            int cap=Math.max(dp(120),(int)(screen*.84f));
            if(MeasureSpec.getMode(heightSpec)!=MeasureSpec.UNSPECIFIED)cap=Math.min(cap,MeasureSpec.getSize(heightSpec));
            super.onMeasure(widthSpec,MeasureSpec.makeMeasureSpec(cap,MeasureSpec.AT_MOST));
        }
    }

    private final class TrashButton extends View {
        private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        TrashButton(){super(MainActivity.this);setFocusable(true);setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(Ui.dark(MainActivity.this)?0x20ffffff:0x10242421),null,Ui.shape(Color.WHITE,dp(22),0)));}
        @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info){super.onInitializeAccessibilityNodeInfo(info);info.setClassName("android.widget.Button");}
        @Override protected void onDraw(Canvas canvas){
            float size=dp(20);int save=canvas.save();canvas.translate((getWidth()-size)/2,(getHeight()-size)/2);canvas.scale(size/24f,size/24f);
            paint.setColor(Ui.muted(MainActivity.this));paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(1.35f);paint.setStrokeCap(Paint.Cap.ROUND);paint.setStrokeJoin(Paint.Join.ROUND);
            canvas.drawLine(4.5f,6.5f,19.5f,6.5f,paint);canvas.drawRoundRect(8.5f,3.5f,15.5f,6.5f,1,1,paint);
            android.graphics.Path bin=new android.graphics.Path();bin.moveTo(6.7f,8.6f);bin.lineTo(7.7f,19);bin.quadTo(7.8f,20.5f,9.3f,20.5f);bin.lineTo(14.7f,20.5f);bin.quadTo(16.2f,20.5f,16.3f,19);bin.lineTo(17.3f,8.6f);canvas.drawPath(bin,paint);
            canvas.drawLine(10,10.5f,10.3f,17.5f,paint);canvas.drawLine(14,10.5f,13.7f,17.5f,paint);canvas.restoreToCount(save);
        }
    }

    private void settingsPage(){
        header("MAKE IT FEEL LIKE YOU","我的偏好","轻一点，顺手一点。");section("随手记录");
        if(ProgressBridge.available(this)){
            toggleRow("电脑同步","允许已授权电脑通过无限进步同步胶囊；关闭后不导出或接收电脑数据",DesktopSync.enabled(this),()->{try{DesktopSync.enable(this,!DesktopSync.enabled(this));show(scroll.getScrollY());}catch(RuntimeException e){toast("设置未保存，请重试。");}});
            toggleRow("与无限进步联动","双方开启后可转入任务；关闭后隐藏入口并暂停同步，已有内容保留",ProgressBridge.enabled(this),()->{
                try{ProgressBridge.setEnabled(this,!ProgressBridge.enabled(this));show(scroll.getScrollY());}
                catch(RuntimeException error){toast("联动设置未保存，请重试。");}
            });
        }
        toggleRow("侧边胶囊","轻点唤醒，静候片刻自动收起",BubbleService.isRunning()&&Settings.canDrawOverlays(this),()->{if(BubbleService.isRunning()){stopService(new Intent(this,BubbleService.class));content.postDelayed(()->show(scroll.getScrollY()),120);}else if(!Settings.canDrawOverlays(this)){enableBubbleAfterPermission=true;startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.parse("package:"+getPackageName())));}else{startBubble();content.postDelayed(()->show(scroll.getScrollY()),180);}});
        settingRow("快捷设置入口","从手机下拉快捷栏开始记录",()->SettingsSupport.showQuickSettings(this));
        section("在合适的时间回来");
        toggleRow("全部胶囊提醒",!FeaturePrefs.remindersEnabled(this)?"已关闭 · 暂停全部推送，保留胶囊":notificationsEnabled()?"行动提醒与灵感回访的总开关":"已开启 · 还需允许系统通知",FeaturePrefs.remindersEnabled(this),this::toggleReminders);
        settingRow("行动推送频率",frequencySummary("action"),()->editFrequency("action"));
        settingRow("测试提醒","立即打开一颗测试胶囊",this::testNotification);
        toggleRow("日历读取",!FeaturePrefs.calendarEnabled(this)?"已关闭 · 停止读取，不改已封存提醒":HolidayCalendar.permitted(this)?"读取节假日，可选择假期或假期前提醒":"已开启 · 还需允许读取日历",FeaturePrefs.calendarEnabled(this),this::toggleCalendar);
        section("重逢一颗灵感");
        toggleRow("灵感推送",!ReminderFrequency.inspirationEnabled(this)?"已关闭 · 收藏仍会保留":!FeaturePrefs.remindersEnabled(this)?"已开启 · 总开关关闭时暂停推送":"重读收藏的金句和构思，受总开关控制",ReminderFrequency.inspirationEnabled(this),this::toggleInspiration);
        settingRow("灵感推送频率",frequencySummary("inspiration"),()->editFrequency("inspiration"));
        section("勿扰设置");
        toggleRow("应用勿扰",ReminderPrefs.enabled(this)?quietRange():"已关闭 · 按所选时间提醒",ReminderPrefs.enabled(this),()->saveQuietHours(!ReminderPrefs.enabled(this),ReminderPrefs.startMinute(this),ReminderPrefs.endMinute(this)));
        settingRow("每日勿扰时段",quietRange(),this::editQuietHours);
        TextView quietRule=muted("系统勿扰优先于应用勿扰。\n手动约定的提醒避开应用勿扰时段；随机掉落和回访会等待下次合适的机会，不集中补发。系统仍可静音或隐藏横幅。",11);quietRule.setLineSpacing(dp(4),1.1f);LinearLayout.LayoutParams ruleLp=lp(-1,-2);ruleLp.topMargin=dp(12);content.addView(quietRule,ruleLp);
        section("我的分类");TextView classHint=muted("点分类管理；「其他」用于未分类的胶囊。",11);classHint.setLineSpacing(dp(3),1);content.addView(classHint);gap(content,11);categoryManagement();
        section("时间快捷项");TextView timeHint=muted("在这里添加相对时间，记录时就能直接选用。\n不选择时间，默认随机掉落。",11);timeHint.setLineSpacing(dp(3),1);content.addView(timeHint);gap(content,11);timePresetManagement();
        section("关于胶囊");settingRow("外观",ThemePrefs.label(this),()->ThemeSettings.show(this));settingRow("功能自检","检查通知、悬浮窗与日历权限",()->startActivity(new Intent(this,DiagnosticsActivity.class)));
        settingRow("项目主页与反馈","GitHub · Moment-Light",()->{
            try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse("https://github.com/SHEKoc36/Moment-Light")));}
            catch(android.content.ActivityNotFoundException e){toast("请在浏览器中打开 github.com/SHEKoc36/Moment-Light");}
        });
        gap(content,30);TextView footer=muted("灵感胶囊 · 0.4.1 Beta / 开源版\n每一颗胶囊，都留在你身边。",10);footer.setGravity(Gravity.CENTER);footer.setLineSpacing(dp(7),1);content.addView(footer);
    }

    private String frequencyDescription(String mode){return "high".equals(mode)?"多些惊喜":"medium".equals(mode)?"适时相遇":"偶尔想起";}
    private String frequencySummary(String kind){String mode=ReminderFrequency.mode(this,kind);return ("high".equals(mode)?"高":"medium".equals(mode)?"中":"低")+" · "+frequencyDescription(mode);}
    private void editFrequency(String kind){
        boolean forInspiration="inspiration".equals(kind);PreferenceForm form=new PreferenceForm(forInspiration?"灵感推送频率":"行动推送频率");
        TextView hint=muted(forInspiration?"为收藏的金句和构思，留一点重逢的机会。灵感推送拥有独立频率，也受全部胶囊提醒开关控制。":"只影响行动胶囊的随机掉落和后续回访；手动约定的首次提醒不受频率限制。",12);hint.setLineSpacing(dp(4),1.1f);form.body.addView(hint,lp(-1,-2));gap(form.body,18);
        String[] selected={ReminderFrequency.mode(this,kind)};String[] modes={"low","medium","high"};String[] titles={"低","中","高"};TextView[] choices=new TextView[3];
        Runnable refresh=()->{for(int i=0;i<choices.length;i++){boolean active=modes[i].equals(selected[0]);TextView choice=choices[i];choice.setBackground(outline(active?Ui.accent():Ui.card(this),24,true));choice.setTextColor(active?0xff242421:Ui.ink(this));choice.setSelected(active);choice.setContentDescription(titles[i]+"，"+frequencyDescription(modes[i])+(active?"，已选择":""));}};
        for(int i=0;i<choices.length;i++){
            final String mode=modes[i];TextView choice=Ui.button(this,titles[i]+" · "+frequencyDescription(mode));choices[i]=choice;choice.setTextSize(14);choice.setFocusable(true);choice.setAccessibilityDelegate(new View.AccessibilityDelegate(){@Override public void onInitializeAccessibilityNodeInfo(View host,AccessibilityNodeInfo info){super.onInitializeAccessibilityNodeInfo(host,info);info.setClassName("android.widget.RadioButton");info.setCheckable(true);info.setChecked(mode.equals(selected[0]));}});form.body.addView(choice,lp(-1,48));if(i<2)gap(form.body,10);choice.setOnClickListener(v->{selected[0]=mode;refresh.run();});
        }
        refresh.run();form.actions("保存",()->{
            try{ReminderFrequency.save(this,kind,selected[0]);}catch(RuntimeException failure){toast("推送频率未能保存，请重试。");return;}
            form.dialog.dismiss();boolean updated=updateReminderSchedule();show(scroll.getScrollY());if(updated)toast("推送频率已保存。");
        });form.show();
    }
    private void toggleInspiration(){
        try{ReminderFrequency.setInspirationEnabled(this,!ReminderFrequency.inspirationEnabled(this));}catch(RuntimeException failure){toast("灵感推送设置未能保存，请重试。");return;}
        updateReminderSchedule();show(scroll.getScrollY());
    }
    private boolean updateReminderSchedule(){
        try{ReminderReceiver.reschedulePending(this);return true;}catch(RuntimeException failure){android.util.Log.e("CapsuleReminders","Unable to update all reminders",failure);toast("设置已保存，部分提醒尚未更新，请重试。");return false;}
    }
    private String clockTime(int minute){return String.format(Locale.getDefault(),"%02d:%02d",minute/60,minute%60);}
    private void toggleReminders(){
        boolean enabled=!FeaturePrefs.remindersEnabled(this);
        try{FeaturePrefs.setRemindersEnabled(this,enabled);}catch(RuntimeException failure){toast("提醒设置未能保存，请重试。");return;}
        try{ReminderReceiver.reschedulePending(this);}catch(RuntimeException failure){android.util.Log.e("CapsuleReminders","Unable to update all reminders",failure);toast("设置已保存，部分提醒尚未更新，请重试。");}
        show(scroll.getScrollY());if(enabled&&!notificationsEnabled())openNotificationSettings();
    }
    private void toggleCalendar(){
        boolean enabled=!FeaturePrefs.calendarEnabled(this);
        try{FeaturePrefs.setCalendarEnabled(this,enabled);}catch(RuntimeException failure){toast("日历设置未能保存，请重试。");return;}
        show(scroll.getScrollY());if(enabled&&!HolidayCalendar.permitted(this))requestPermissions(new String[]{Manifest.permission.READ_CALENDAR},2);
    }
    private String quietRange(){int start=ReminderPrefs.startMinute(this),end=ReminderPrefs.endMinute(this);return clockTime(start)+" — "+clockTime(end)+(start>end?" · 跨夜":"");}
    private boolean saveQuietHours(boolean enabled,int start,int end){
        if(start==end){toast("开始和结束时间不能相同。");return false;}
        try{ReminderPrefs.save(this,enabled,start,end);}catch(RuntimeException failure){toast("勿扰设置未能保存，请重试。");return false;}
        try{ReminderReceiver.reschedulePending(this);}catch(RuntimeException failure){android.util.Log.e("CapsuleQuiet","Unable to reschedule all reminders",failure);toast("设置已保存，部分提醒尚未更新，请重试。");}
        show(scroll.getScrollY());return true;
    }
    private void editQuietHours(){
        PreferenceForm form=new PreferenceForm("每天安静一会儿");
        TextView hint=muted("每天重复，可跨越午夜。保存时段不会自动开启应用勿扰。",12);hint.setLineSpacing(dp(4),1.1f);form.body.addView(hint,lp(-1,-2));gap(form.body,20);
        int[] times={ReminderPrefs.startMinute(this),ReminderPrefs.endMinute(this)};
        form.body.addView(muted("开始时间",11));gap(form.body,8);TextView start=Ui.button(this,clockTime(times[0]));form.body.addView(start,lp(-1,48));gap(form.body,16);
        form.body.addView(muted("结束时间",11));gap(form.body,8);TextView end=Ui.button(this,clockTime(times[1]));form.body.addView(end,lp(-1,48));
        start.setOnClickListener(v->pickQuietTime("开始时间",times[0],minute->{times[0]=minute;start.setText(clockTime(minute));}));
        end.setOnClickListener(v->pickQuietTime("结束时间",times[1],minute->{times[1]=minute;end.setText(clockTime(minute));}));
        form.actions("保存",()->{if(times[0]==times[1]){toast("开始和结束时间不能相同。");return;}if(saveQuietHours(ReminderPrefs.enabled(this),times[0],times[1]))form.dialog.dismiss();});form.show();
    }
    private void pickQuietTime(String title,int minute,java.util.function.IntConsumer result){
        TimePickerDialog picker=new TimePickerDialog(this,(view,hour,min)->result.accept(hour*60+min),minute/60,minute%60,true);picker.setTitle(title);
        capsuleDialogs.add(picker);picker.setOnDismissListener(d->capsuleDialogs.remove(picker));picker.show();picker.getButton(android.content.DialogInterface.BUTTON_POSITIVE).setTextColor(Ui.ink(this));picker.getButton(android.content.DialogInterface.BUTTON_NEGATIVE).setTextColor(Ui.muted(this));
    }
    private void timePresetManagement(){
        FlowRow tags=new FlowRow();
        for(TimePresets.Preset p:TimePresets.list(this)){
            TextView chip=muted(p.label+" · "+p.description(),12);chip.setSingleLine();chip.setEllipsize(TextUtils.TruncateAt.END);chip.setMaxWidth(getResources().getDisplayMetrics().widthPixels-dp(48));chip.setGravity(Gravity.CENTER);chip.setPadding(dp(13),0,dp(13),0);
            GradientDrawable background=Ui.shape(Ui.bg(this),dp(24),0);background.setStroke(dp(1),Ui.line(this));chip.setBackground(background);chip.setContentDescription(p.label+"，"+p.description()+"，点按管理");chip.setOnClickListener(v->removeTimePreset(p));tags.addView(chip,new ViewGroup.LayoutParams(-2,dp(38)));
        }
        TextView add=muted("＋ 添加时间",12);add.setGravity(Gravity.CENTER);add.setPadding(dp(12),0,dp(12),0);add.setOnClickListener(v->addTimePreset());tags.addView(add,new ViewGroup.LayoutParams(-2,dp(38)));content.addView(tags,lp(-1,-2));
    }
    private void removeTimePreset(TimePresets.Preset preset){
        PreferenceForm form=new PreferenceForm("移除时间快捷项？");form.body.addView(label(preset.label,16,true));gap(form.body,7);form.body.addView(muted(preset.description(),12));gap(form.body,18);
        TextView hint=muted("只移除这个选项，已封存胶囊的提醒时间会保留。",12);hint.setLineSpacing(dp(4),1.1f);form.body.addView(hint,lp(-1,-2));
        form.actions("移除",()->{try{TimePresets.remove(this,preset.id);form.dialog.dismiss();show(scroll.getScrollY());toast("时间快捷项已移除。");}catch(RuntimeException failure){toast("暂时无法移除，请重试。");}});form.show();
    }
    private EditText preferenceInput(String hint,int inputType){
        EditText input=new EditText(this);input.setSingleLine();input.setInputType(inputType);input.setTextSize(15);input.setTextColor(Ui.ink(this));input.setHintTextColor(Ui.muted(this));input.setHint(hint);input.setPadding(dp(14),0,dp(14),0);input.setBackground(Ui.pill(this,Ui.card(this)));return input;
    }
    private void addTimePreset(){
        PreferenceForm form=new PreferenceForm("新的时间快捷项");form.body.addView(muted("名称",11));gap(form.body,8);
        EditText name=preferenceInput("例如：午后再想",android.text.InputType.TYPE_CLASS_TEXT);name.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(40)});form.body.addView(name,lp(-1,48));gap(form.body,17);
        form.body.addView(muted("封存后多久提醒",11));gap(form.body,8);EditText amount=preferenceInput("数量",android.text.InputType.TYPE_CLASS_NUMBER);amount.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(6)});amount.setText("2");form.body.addView(amount,lp(-1,48));gap(form.body,12);
        int[] unit={1};LinearLayout units=row();TextView[] buttons=new TextView[3];
        Runnable refreshUnits=()->{for(int n=0;n<buttons.length;n++){buttons[n].setBackground(outline(n==unit[0]?Ui.accent():Ui.card(this),24,true));buttons[n].setTextColor(n==unit[0]?0xff242421:Ui.ink(this));buttons[n].setSelected(n==unit[0]);}};
        for(int i=0;i<3;i++){final int selected=i;TextView b=Ui.button(this,TimePresets.UNITS[i]);b.setTextSize(13);buttons[i]=b;LinearLayout.LayoutParams p=lp(0,44);p.weight=1;if(i<2)p.rightMargin=dp(8);units.addView(b,p);b.setOnClickListener(v->{unit[0]=selected;refreshUnits.run();});}refreshUnits.run();form.body.addView(units,lp(-1,-2));gap(form.body,14);
        TextView hint=muted("按封存时刻计算，最长 365 天。",11);form.body.addView(hint,lp(-1,-2));
        form.actions("添加",()->{
            int count;try{count=Integer.parseInt(amount.getText().toString().trim());}catch(NumberFormatException error){amount.setError("填写大于 0 的整数");return;}
            if(count<=0){amount.setError("填写大于 0 的整数");return;}
            try{TimePresets.add(this,name.getText().toString(),count,unit[0]);form.dialog.dismiss();show(scroll.getScrollY());toast("已加入时间选择。");}
            catch(IllegalArgumentException error){toast(error.getMessage());}
            catch(RuntimeException error){toast("时间快捷项未能保存，请重试。");}
        });form.show();
    }
    private final class PreferenceForm {
        final Dialog dialog=new Dialog(MainActivity.this,Ui.dark(MainActivity.this)?android.R.style.Theme_Material_NoActionBar:android.R.style.Theme_Material_Light_NoActionBar);
        final LinearLayout body=column();
        PreferenceForm(String title){dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);body.setPadding(dp(24),dp(25),dp(24),dp(25));body.setFocusableInTouchMode(true);body.addView(label(title,20,true),lp(-1,-2));gap(body,20);}
        void actions(String name,Runnable save){gap(body,24);LinearLayout buttons=row();TextView cancel=Ui.button(MainActivity.this,"取消");cancel.setTextSize(13);TextView yes=Ui.primary(MainActivity.this,name);yes.setTextSize(13);LinearLayout.LayoutParams p=lp(0,48);p.weight=1;p.rightMargin=dp(10);buttons.addView(cancel,p);buttons.addView(yes,new LinearLayout.LayoutParams(0,dp(48),1));body.addView(buttons,lp(-1,-2));cancel.setOnClickListener(v->dialog.dismiss());yes.setOnClickListener(v->save.run());}
        void show(){CappedDialogScroll viewport=new CappedDialogScroll();viewport.setVerticalScrollBarEnabled(false);viewport.setBackground(Ui.paper(MainActivity.this,false));viewport.addView(body,new ScrollView.LayoutParams(-1,-2));presentCapsuleDialog(dialog,viewport,Math.min(getResources().getDisplayMetrics().widthPixels-dp(40),dp(360)),Gravity.CENTER);body.requestFocus();dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);}
    }
    private void section(String name){gap(content,23);TextView kicker=muted(name,11);kicker.setLetterSpacing(.08f);content.addView(kicker);gap(content,12);divider(content,0);}
    private void divider(LinearLayout parent,int margin){View line=new View(this);line.setBackgroundColor(Ui.line(this));LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,Math.max(1,dp(.6f)));p.topMargin=dp(margin);parent.addView(line,p);}
    private LinearLayout settingText(String title,String subtitle){LinearLayout words=column();words.addView(label(title,14,false));gap(words,6);TextView detail=muted(subtitle,11);detail.setLineSpacing(dp(2),1);words.addView(detail);return words;}
    private void settingRow(String title,String subtitle,Runnable click){LinearLayout line=row();line.setPadding(0,dp(16),0,dp(16));line.setMinimumHeight(dp(72));line.addView(settingText(title,subtitle),new LinearLayout.LayoutParams(0,-2,1));if(click!=null){LineIcon arrow=new LineIcon(this,"arrow");arrow.setColor(Ui.muted(this));LinearLayout.LayoutParams ap=lp(15,15);ap.leftMargin=dp(16);line.addView(arrow,ap);line.setFocusable(true);line.setOnClickListener(v->click.run());}content.addView(line,lp(-1,-2));divider(content,0);}
    private void toggleRow(String title,String subtitle,boolean value,Runnable click){LinearLayout line=row();line.setPadding(0,dp(12),0,dp(12));line.setMinimumHeight(dp(74));line.addView(settingText(title,subtitle),new LinearLayout.LayoutParams(0,-2,1));Toggle toggle=new Toggle(value,title);LinearLayout.LayoutParams p=lp(52,48);p.leftMargin=dp(12);line.addView(toggle,p);toggle.setOnClickListener(v->click.run());content.addView(line,lp(-1,-2));divider(content,0);}
    private void categoryManagement(){FlowRow tags=new FlowRow();for(String name:store.categories()){TextView t=muted(name,12);t.setGravity(Gravity.CENTER);t.setPadding(dp(13),dp(8),dp(13),dp(8));GradientDrawable d=Ui.shape(Ui.bg(this),dp(24),0);d.setStroke(dp(1),Ui.line(this));t.setBackground(d);t.setOnClickListener(v->{if("其他".equals(name)){toast("未选择分类的胶囊，会保存在「其他」。");return;}new android.app.AlertDialog.Builder(this).setTitle("删除「"+name+"」分类？").setMessage("已有胶囊会保留原分类名称和内容。").setNegativeButton("取消",null).setPositiveButton("删除",(dialog,which)->{store.deleteCategory(name);show(scroll.getScrollY());}).show();});tags.addView(t,new ViewGroup.LayoutParams(-2,dp(38)));}TextView add=muted("＋ 添加",12);add.setGravity(Gravity.CENTER);add.setPadding(dp(12),dp(8),dp(12),dp(8));add.setOnClickListener(v->addCategory());tags.addView(add,new ViewGroup.LayoutParams(-2,dp(38)));content.addView(tags,lp(-1,-2));}
    private void addCategory(){EditText input=new EditText(this);input.setSingleLine();input.setHint("分类名称");input.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(20)});FrameLayout pad=new FrameLayout(this);pad.setPadding(dp(22),dp(6),dp(22),dp(6));pad.addView(input);android.app.AlertDialog dialog=new android.app.AlertDialog.Builder(this).setTitle("新的灵感分类").setView(pad).setNegativeButton("取消",null).setPositiveButton("添加",null).create();dialog.setOnShowListener(d->dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).setOnClickListener(v->{String name=input.getText().toString().trim();if(name.isEmpty()){input.setError("给分类起个名字");return;}store.addCategory(name);dialog.dismiss();show(scroll.getScrollY());}));dialog.show();}
    private boolean notificationsEnabled(){NotificationManager nm=getSystemService(NotificationManager.class);if(!nm.areNotificationsEnabled())return false;NotificationChannel c=nm.getNotificationChannel(ReminderReceiver.CHANNEL);return c==null||c.getImportance()!=NotificationManager.IMPORTANCE_NONE;}
    private void openNotificationSettings(){if(Build.VERSION.SDK_INT>=33&&checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED){requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},1);return;}startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,getPackageName()));}
    private void testNotification(){if(!FeaturePrefs.remindersEnabled(this)){toast("请先开启胶囊提醒。");return;}if(!notificationsEnabled()){openNotificationSettings();toast("允许提醒后，再点一次测试提醒。");return;}long id=store.add("这是你的测试胶囊。点击「完成」，结束这一次提醒。","测试","立即测试",System.currentTimeMillis());sendBroadcast(new Intent(this,ReminderReceiver.class).setAction("SHOW").putExtra("id",id));toast("已安排测试提醒，遵循应用与系统勿扰设置。");}
    private void startBubble(){try{startForegroundService(new Intent(this,BubbleService.class));}catch(RuntimeException e){toast("悬浮入口暂时未开启，请重试。");}}
    private void toast(String text){Toast.makeText(this,text,Toast.LENGTH_SHORT).show();}

    private final class DashedRule extends View {private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);DashedRule(){super(MainActivity.this);}protected void onDraw(Canvas c){paint.setColor(Ui.line(MainActivity.this));paint.setStrokeWidth(dp(.7f));for(float x=0;x<getWidth();x+=dp(6))c.drawLine(x,getHeight()/2f,Math.min(x+dp(3),getWidth()),getHeight()/2f,paint);}}
    private final class Toggle extends View {private final boolean checked;private final Paint paint=new Paint(3);Toggle(boolean checked,String name){super(MainActivity.this);this.checked=checked;setFocusable(true);setContentDescription(name+(checked?"，已开启":"，未开启"));}public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info){super.onInitializeAccessibilityNodeInfo(info);info.setClassName("android.widget.Switch");info.setCheckable(true);info.setChecked(checked);}protected void onDraw(Canvas c){float left=(getWidth()-dp(39))/2f,top=(getHeight()-dp(23))/2f;paint.setStyle(Paint.Style.FILL);paint.setColor(checked?Ui.accent():Ui.line(MainActivity.this));c.drawRoundRect(left,top,left+dp(39),top+dp(23),dp(12),dp(12),paint);paint.setColor(checked?0xff5a5848:Ui.muted(MainActivity.this));paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(dp(.8f));c.drawRoundRect(left,top,left+dp(39),top+dp(23),dp(12),dp(12),paint);float cx=left+dp(checked?27.5f:11.5f),cy=top+dp(11.5f);paint.setStyle(Paint.Style.FILL);paint.setColor(0xfffffefa);c.drawCircle(cx,cy,dp(7.6f),paint);paint.setColor(0xff8a8879);paint.setStyle(Paint.Style.STROKE);c.drawCircle(cx,cy,dp(7.6f),paint);}}
    private final class FlowRow extends ViewGroup {FlowRow(){super(MainActivity.this);}protected void onMeasure(int widthSpec,int heightSpec){int available=MeasureSpec.getSize(widthSpec),x=0,y=0,lineHeight=0;for(int i=0;i<getChildCount();i++){View child=getChildAt(i);measureChild(child,widthSpec,heightSpec);if(x>0&&x+child.getMeasuredWidth()>available){y+=lineHeight+dp(8);x=0;lineHeight=0;}x+=child.getMeasuredWidth()+dp(7);lineHeight=Math.max(lineHeight,child.getMeasuredHeight());}setMeasuredDimension(available,resolveSize(y+lineHeight,heightSpec));}protected void onLayout(boolean changed,int l,int t,int r,int b){int x=0,y=0,lineHeight=0;for(int i=0;i<getChildCount();i++){View child=getChildAt(i);if(x>0&&x+child.getMeasuredWidth()>getWidth()){y+=lineHeight+dp(8);x=0;lineHeight=0;}child.layout(x,y,x+child.getMeasuredWidth(),y+child.getMeasuredHeight());x+=child.getMeasuredWidth()+dp(7);lineHeight=Math.max(lineHeight,child.getMeasuredHeight());}}}
}
