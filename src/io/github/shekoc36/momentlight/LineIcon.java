package io.github.shekoc36.momentlight;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

/** Small 24-unit line icons; action labels are supplied by their containing controls. */
public final class LineIcon extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final String name;
    private int color;

    public LineIcon(Context context, String name) {
        super(context);
        this.name = name == null ? "capsule" : name;
        color = Ui.ink(context);
        paint.setStrokeWidth(1.5f); paint.setStrokeCap(Paint.Cap.ROUND); paint.setStrokeJoin(Paint.Join.ROUND);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }
    public void setColor(int value) { color=value; invalidate(); }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        setMeasuredDimension(resolveSize(Ui.dp(getContext(),24),widthSpec),
                resolveSize(Ui.dp(getContext(),24),heightSpec));
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w=getWidth()-getPaddingLeft()-getPaddingRight();
        float h=getHeight()-getPaddingTop()-getPaddingBottom();
        float scale=Math.min(w,h)/24f;
        if(scale<=0)return;
        canvas.save();
        canvas.translate(getPaddingLeft()+(w-24*scale)/2f,getPaddingTop()+(h-24*scale)/2f);
        canvas.scale(scale,scale);
        paint.setStyle(Paint.Style.STROKE); paint.setColor(color); paint.setStrokeWidth(1.5f);
        switch(name){
            case "plus":
                canvas.drawLine(12,5,12,19,paint);canvas.drawLine(5,12,19,12,paint);break;
            case "close":
                canvas.drawLine(6,6,18,18,paint);canvas.drawLine(18,6,6,18,paint);break;
            case "clock":
                canvas.drawCircle(12,12,8.5f,paint);path.reset();path.moveTo(12,7);path.lineTo(12,12);path.lineTo(15.5f,14);canvas.drawPath(path,paint);break;
            case "tag":
                path.reset();path.moveTo(13,3.5f);path.lineTo(20.5f,3.5f);path.lineTo(20.5f,11);path.lineTo(11,20.5f);path.lineTo(3.5f,13);path.close();canvas.drawPath(path,paint);canvas.drawCircle(16.5f,7.5f,1,paint);break;
            case "chevron":
                path.reset();path.moveTo(7,10);path.lineTo(12,15);path.lineTo(17,10);canvas.drawPath(path,paint);break;
            case "arrow":
                canvas.drawLine(4,12,20,12,paint);path.reset();path.moveTo(14,6);path.lineTo(20,12);path.lineTo(14,18);canvas.drawPath(path,paint);break;
            case "sliders":
                canvas.drawLine(4,6,7,6,paint);canvas.drawLine(11,6,20,6,paint);canvas.drawLine(4,12,13,12,paint);canvas.drawLine(17,12,20,12,paint);canvas.drawLine(4,18,6,18,paint);canvas.drawLine(10,18,20,18,paint);canvas.drawCircle(9,6,2,paint);canvas.drawCircle(15,12,2,paint);canvas.drawCircle(8,18,2,paint);break;
            case "lock":
                canvas.drawRoundRect(5,10,19,20,2,2,paint);path.reset();path.moveTo(8,10);path.lineTo(8,7);path.cubicTo(8,1.5f,16,1.5f,16,7);path.lineTo(16,10);canvas.drawPath(path,paint);canvas.drawLine(12,14,12,16,paint);break;
            case "check":
                path.reset();path.moveTo(5,12);path.lineTo(10,17);path.lineTo(19,7);canvas.drawPath(path,paint);break;
            case "capsule":
            default:
                canvas.save();canvas.rotate(-35,12,12);canvas.drawRoundRect(2.5f,6.5f,21.5f,17.5f,5.5f,5.5f,paint);canvas.drawLine(12,6.5f,12,17.5f,paint);canvas.restore();break;
        }
        canvas.restore();
    }
}
