package io.github.shekoc36.momentlight;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

final class ThemeSettings {
    static void show(Activity activity){
        Dialog dialog=new Dialog(activity,Ui.dark(activity)?android.R.style.Theme_Material_NoActionBar:android.R.style.Theme_Material_Light_NoActionBar);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout paper=new LinearLayout(activity);paper.setOrientation(1);int pad=Ui.dp(activity,24);paper.setPadding(pad,pad,pad,pad);paper.setBackground(Ui.paper(activity,false));
        TextView title=Ui.text(activity,"选择外观",20,true);paper.addView(title);
        String[] values={"system","light","dark"},labels={"跟随系统","浅色","深色"};
        for(int i=0;i<values.length;i++){
            String mode=values[i];TextView choice=Ui.button(activity,labels[i]+(mode.equals(ThemePrefs.mode(activity))?"  ✓":""));
            LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,Ui.dp(activity,48));p.topMargin=Ui.dp(activity,12);paper.addView(choice,p);
            choice.setOnClickListener(v->{try{ThemePrefs.set(activity,mode);LaunchMotion.updateSplashTheme(activity);dialog.dismiss();BubbleService.refreshAppearance();activity.recreate();}catch(RuntimeException error){Toast.makeText(activity,"暂时无法保存外观，请重试",Toast.LENGTH_SHORT).show();}});
        }
        TextView cancel=Ui.text(activity,"取消",13,false);cancel.setGravity(Gravity.CENTER);paper.addView(cancel,new LinearLayout.LayoutParams(-1,Ui.dp(activity,46)));cancel.setOnClickListener(v->dialog.dismiss());
        View decor=activity.getWindow().getDecorView();
        View.OnAttachStateChangeListener listener=new View.OnAttachStateChangeListener(){public void onViewAttachedToWindow(View v){}public void onViewDetachedFromWindow(View v){dialog.dismiss();}};
        decor.addOnAttachStateChangeListener(listener);dialog.setOnDismissListener(d->decor.removeOnAttachStateChangeListener(listener));
        dialog.setContentView(paper);dialog.setCanceledOnTouchOutside(true);dialog.show();
        Window window=dialog.getWindow();if(window!=null){window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));window.setLayout(Math.min(activity.getResources().getDisplayMetrics().widthPixels-Ui.dp(activity,40),Ui.dp(activity,360)),-2);}
    }
}
