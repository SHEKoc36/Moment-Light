package io.github.shekoc36.momentlight;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;

/** A short entry transition; capture and Quick Settings never use this path. */
final class LaunchMotion {
    private static boolean entered;

    static void updateSplashTheme(Activity activity) {
        if (Build.VERSION.SDK_INT >= 31) {
            String mode=ThemePrefs.mode(activity);
            int theme="light".equals(mode)?R.style.CapsuleLaunchLight:
                    "dark".equals(mode)?R.style.CapsuleLaunchDark:R.style.CapsuleLaunch;
            activity.getSplashScreen().setSplashScreenTheme(theme);
        }
    }

    static void play(Activity activity, boolean fresh) {
        updateSplashTheme(activity);
        // Android 12+ already animates our two-piece vector in its starting window.
        // Use its exit callback so we do not put a second splash page in front of the app.
        if (Build.VERSION.SDK_INT >= 31) {
            activity.getSplashScreen().setOnExitAnimationListener(splash -> {
                if (!fresh || !ValueAnimator.areAnimatorsEnabled() || activity.isFinishing() || activity.isDestroyed()) {
                    splash.remove(); return;
                }
                splash.animate().alpha(0f).setDuration(180).withEndAction(splash::remove).start();
            });
            return;
        }
        if (!fresh || entered || !ValueAnimator.areAnimatorsEnabled()) return;
        entered=true;
        ViewGroup root=activity.findViewById(android.R.id.content);
        if (root==null || root.getChildCount()==0) return;
        FrameLayout cover=new FrameLayout(activity);
        cover.setBackgroundColor(Ui.bg(activity));
        cover.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        CapsuleGlyph capsule=new CapsuleGlyph(activity);
        cover.addView(capsule,new FrameLayout.LayoutParams(Ui.dp(activity,170),Ui.dp(activity,90),Gravity.CENTER));
        root.addView(cover,new ViewGroup.LayoutParams(-1,-1));
        ValueAnimator motion=ValueAnimator.ofFloat(0f,1f);
        motion.setDuration(480);
        motion.setInterpolator(new DecelerateInterpolator());
        motion.addUpdateListener(value -> {
            float f=(float)value.getAnimatedValue();
            capsule.setOpenFraction(Math.min(1f,f*1.3f));
            cover.setAlpha(1f-Math.max(0f,(f-.45f)/.55f));
        });
        motion.addListener(new AnimatorListenerAdapter(){
            @Override public void onAnimationEnd(Animator a){ if(cover.getParent()==root)root.removeView(cover); }
        });
        cover.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener(){
            public void onViewAttachedToWindow(View v){}
            public void onViewDetachedFromWindow(View v){motion.cancel();}
        });
        // A tap skips the decoration instead of triggering a partly covered control.
        cover.setOnTouchListener((v,event)->{motion.end();return true;});
        cover.post(()->{if(cover.getParent()==root&&!activity.isFinishing()&&!activity.isDestroyed())motion.start();});
    }
}
