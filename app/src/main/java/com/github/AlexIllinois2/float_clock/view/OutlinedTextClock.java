package com.github.AlexIllinois2.float_clock.view;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.text.Layout;
import android.widget.TextClock;

/**
 * 带黑色轮廓描边的 TextClock。
 * 在正常填充绘制之前，先用描边方式把文字画一遍黑色轮廓，
 * 配合白色文字 + 阴影，保证无论屏幕背后显示什么内容都清晰可见。
 */
public class OutlinedTextClock extends TextClock {

    public OutlinedTextClock(Context context) {
        super(context);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        Layout layout = getLayout();
        if (layout != null) {
            Paint paint = getPaint();
            int fillColor = paint.getColor();
            float strokeWidth = Math.max(2f, getTextSize() / 10f);

            // 轮廓层：黑色描边，保证在任意背景下文字都有对比度
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(strokeWidth);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setColor(Color.BLACK);
            canvas.save();
            canvas.translate(getCompoundPaddingLeft(), getExtendedPaddingTop());
            layout.draw(canvas);
            canvas.restore();

            // 恢复填充属性，交给父类画正常文字（含阴影）
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(fillColor);
        }
        super.onDraw(canvas);
    }
}
