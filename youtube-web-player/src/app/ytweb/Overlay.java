package app.ytweb;

import android.content.Context;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.FrameLayout;

/**
 * Holds the web player over YouTube's player. Taps and sideways drags go to the web player (its
 * controls, seeking); vertical drags go to YouTube's own UI underneath, so swiping down still
 * minimizes the player and swiping up or down still enters and leaves full screen. In the mini
 * player every touch goes to YouTube. (The two-finger long press menu is {@link MenuGesture}.)
 */
final class Overlay extends FrameLayout {
    boolean passthrough;

    private final int slop;

    private float downX;
    private float downY;
    private long downTime;
    private boolean forwarding;
    private View target;

    Overlay(Context context) {
        super(context);
        this.slop = ViewConfiguration.get(context).getScaledTouchSlop();
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        if (passthrough && ev.getActionMasked() == MotionEvent.ACTION_DOWN) {
            return false; // the parent passes it on to YouTube's views underneath
        }
        return super.dispatchTouchEvent(ev);
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent ev) {
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = ev.getX();
                downY = ev.getY();
                downTime = ev.getDownTime();
                forwarding = false;
                target = null;
                return false;
            case MotionEvent.ACTION_MOVE:
                if (ev.getPointerCount() == 1) {
                    float dx = ev.getX() - downX;
                    float dy = ev.getY() - downY;
                    if (Math.abs(dy) > slop * 2 && Math.abs(dy) > Math.abs(dx) * 2) {
                        target = targetUnder(downX, downY);
                        if (target != null) {
                            forwarding = true;
                            MotionEvent down = MotionEvent.obtain(downTime, ev.getEventTime(),
                                    MotionEvent.ACTION_DOWN, downX, downY, 0);
                            forward(down);
                            down.recycle();
                            forward(ev);
                            return true; // the web player gets ACTION_CANCEL
                        }
                    }
                }
                return false;
            default:
                return false;
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        if (forwarding && target != null) {
            forward(ev);
            int action = ev.getActionMasked();
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                forwarding = false;
                target = null;
            }
        }
        return true;
    }

    /** The topmost of YouTube's views (our siblings) under a point in this view. */
    private View targetUnder(float x, float y) {
        if (!(getParent() instanceof ViewGroup)) {
            return null;
        }
        ViewGroup parent = (ViewGroup) getParent();
        float px = x + getX() + parent.getScrollX();
        float py = y + getY() + parent.getScrollY();
        for (int i = parent.getChildCount() - 1; i >= 0; i--) {
            View child = parent.getChildAt(i);
            if (child == this || child.getVisibility() != VISIBLE) {
                continue;
            }
            if (px >= child.getX() && px < child.getX() + child.getWidth()
                    && py >= child.getY() && py < child.getY() + child.getHeight()) {
                return child;
            }
        }
        return null;
    }

    /** Sends an event, in this view's coordinates, to {@link #target} in its coordinates. */
    private void forward(MotionEvent ev) {
        ViewGroup parent = (ViewGroup) getParent();
        if (parent == null || target == null) {
            return;
        }
        MotionEvent e = MotionEvent.obtain(ev);
        e.offsetLocation(getX() + parent.getScrollX() - target.getX(),
                getY() + parent.getScrollY() - target.getY());
        target.dispatchTouchEvent(e);
        e.recycle();
    }
}
