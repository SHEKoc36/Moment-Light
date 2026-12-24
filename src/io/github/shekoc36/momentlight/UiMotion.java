package io.github.shekoc36.momentlight;

import android.animation.ValueAnimator;
import android.view.View;
import android.view.animation.PathInterpolator;

final class UiMotion {
    static final PathInterpolator EASE_OUT=new PathInterpolator(.2f,.7f,.2f,1f);

    static void reveal(View view,float distanceDp,long duration){
        if(view==null||!ValueAnimator.areAnimatorsEnabled())return;
        view.setAlpha(.55f);
        view.setTranslationY(distanceDp*view.getResources().getDisplayMetrics().density);
        view.animate().alpha(1f).translationY(0f).setDuration(duration).setInterpolator(EASE_OUT).start();
    }
}
