package mn.mondrive.app;

import android.content.Context;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.widget.LinearLayout;

/** Аппын бүх дэлгэцийг агуулна. Activity болон хөвөгч цонхны хооронд бүхлээрээ зөөгддөг. */
class Shell extends LinearLayout {
    interface Listener {
        void onTouchInside(boolean inside);
        void onBack();
    }

    Listener listener;

    Shell(Context c) {
        super(c);
        setOrientation(VERTICAL);
    }

    @Override public boolean dispatchTouchEvent(MotionEvent e) {
        if (listener != null) {
            if (e.getActionMasked() == MotionEvent.ACTION_OUTSIDE) {
                listener.onTouchInside(false);
                return true;
            }
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) listener.onTouchInside(true);
        }
        return super.dispatchTouchEvent(e);
    }

    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        if (listener != null && e.getKeyCode() == KeyEvent.KEYCODE_BACK) {
            if (e.getAction() == KeyEvent.ACTION_UP && !e.isCanceled()) listener.onBack();
            return true;
        }
        return super.dispatchKeyEvent(e);
    }
}
