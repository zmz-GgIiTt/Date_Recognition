package cn.datecheck.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.view.View;

/** Small vector marks and viewfinder illustration, with no bitmap or font assets. */
final class Artwork extends View {
    enum Kind { MARK, CAMERA, GALLERY, ARROW, CAP, BOOK }
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Kind kind;
    private final int color;

    Artwork(Context context, Kind kind, int color) {
        super(context);
        this.kind = kind;
        this.color = color;
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    @Override protected void onDraw(Canvas c) {
        super.onDraw(c);
        int extent = kind == Kind.CAP ? 152 : 24;
        float scale = Math.min(getWidth(), getHeight()) / (float) extent;
        c.translate((getWidth() - extent * scale) / 2, (getHeight() - extent * scale) / 2);
        c.scale(scale, scale);
        stroke(color, 1.8f);
        switch (kind) {
            case BOOK:
                Path book = new Path();
                for(int side:new int[]{-1,1}){
                    book.moveTo(12,6);
                    book.quadTo(12+side*4,3.5f,12+side*10,5);
                    book.lineTo(12+side*10,19);
                    book.quadTo(12+side*4,17.5f,12,20);
                    book.close();
                }
                c.drawPath(book,paint);
                break;
            case CAMERA:
                Path frame = new Path();
                frame.moveTo(4, 6.5f);
                frame.lineTo(7, 6.5f);
                frame.lineTo(9, 3.5f);
                frame.lineTo(15, 3.5f);
                frame.lineTo(17, 6.5f);
                frame.lineTo(20, 6.5f);
                frame.quadTo(22, 6.5f, 22, 8.5f);
                frame.lineTo(22, 18);
                frame.quadTo(22, 20, 20, 20);
                frame.lineTo(4, 20);
                frame.quadTo(2, 20, 2, 18);
                frame.lineTo(2, 8.5f);
                frame.quadTo(2, 6.5f, 4, 6.5f);
                c.drawPath(frame, paint);
                c.drawCircle(12, 13, 4, paint);
                break;
            case GALLERY:
                c.drawRoundRect(2.5f, 3, 21.5f, 21, 3, 3, paint);
                c.drawCircle(8, 8.5f, 1.6f, paint);
                c.drawLines(new float[]{3, 17, 8, 13, 8, 13, 11, 16, 11, 16, 16, 10, 16, 10, 21, 16}, paint);
                break;
            case ARROW:
                c.drawLines(new float[]{9, 6, 15, 12, 15, 12, 9, 18}, paint);
                break;
            case MARK:
                fill(color);
                c.drawRoundRect(0, 0, 24, 24, 7, 7, paint);
                stroke(Color.WHITE, 1.5f);
                corners(c, 24, 5, 3);
                c.drawLines(new float[]{8, 12, 11, 15, 11, 15, 16, 9}, paint);
                break;
            case CAP:
                cap(c);
                break;
        }
    }

    private void stroke(int tint, float width) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(width);
        paint.setColor(tint);
    }

    private void fill(int tint) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(tint);
    }

    private void corners(Canvas c, int side, int inset, int length) {
        for (int n = 0; n < 4; n++) {
            c.drawLine(inset, inset, inset + length, inset, paint);
            c.drawLine(inset, inset, inset, inset + length, paint);
            c.rotate(90, side / 2f, side / 2f);
        }
    }

    private void cap(Canvas c) {
        stroke(color, 2.5f);
        corners(c, 152, 8, 18);
        fill(0xffb3d8cf);
        c.drawCircle(76, 80, 60, paint);
        fill(0xffffffff);
        c.drawCircle(76, 75, 60, paint);
        stroke(0xff9ac6bc, 1.5f);
        c.drawCircle(76, 75, 60, paint);
        for (int i = 0; i < 72; i++) {
            c.drawLine(76, 17, 76, 20, paint);
            c.rotate(5, 76, 75);
        }
        fill(0xff315f57);
        paint.setTextSize(12);
        paint.setTypeface(Typeface.MONOSPACE);
        for (int y : new int[]{70, 89}) {
            c.drawText(y == 70 ? "PD" : "BB", 35, y, paint);
            for (int j = 0; j < 8; j++) c.drawCircle(59 + j * 8, y - 4, 1.7f, paint);
        }
    }
}
