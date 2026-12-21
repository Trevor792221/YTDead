package app.ytweb;

import android.app.Activity;
import android.graphics.RectF;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.view.Window;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;

/**
 * A two-finger long press on the video opens the web player's menu. Watched at the window, ahead
 * of every view, so it works over the web player and over YouTube's own player alike.
 */
final class MenuGesture implements InvocationHandler {
    private static final long PRESS_MS = 600;

    interface Host {
        /** The player's bounds in window coordinates; false when there is no player on screen. */
        boolean playerBounds(RectF out);

        void showMenu();
    }

    private final Window.Callback original;
    private final Host host;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final RectF bounds = new RectF();
    private final int slop;

    private boolean swallowing;
    private final float[] start = new float[4];

    private final Runnable press = new Runnable() {
        @Override
        public void run() {
            swallowing = true;
            // Whatever the two fingers were doing in the page or YouTube's UI ends here.
            long now = SystemClock.uptimeMillis();
            MotionEvent cancel = MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, 0, 0, 0);
            original.dispatchTouchEvent(cancel);
            cancel.recycle();
            host.showMenu();
        }
    };

    private MenuGesture(Window.Callback original, Host host, int slop) {
        this.original = original;
        this.host = host;
        this.slop = slop;
    }

    static void install(Activity activity, Host host) {
        Window window = activity.getWindow();
        Window.Callback current = window.getCallback();
        if (current == null || Proxy.isProxyClass(current.getClass())
                && Proxy.getInvocationHandler(current) instanceof MenuGesture) {
            return;
        }
        MenuGesture gesture = new MenuGesture(current, host,
                ViewConfiguration.get(activity).getScaledTouchSlop());
        window.setCallback((Window.Callback) Proxy.newProxyInstance(
                Window.Callback.class.getClassLoader(), new Class<?>[]{Window.Callback.class}, gesture));
    }

    @Override
    public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
        if ("dispatchTouchEvent".equals(method.getName()) && args != null && args.length == 1
                && args[0] instanceof MotionEvent) {
            if (onTouch((MotionEvent) args[0])) {
                return true;
            }
        }
        try {
            return method.invoke(original, args);
        } catch (InvocationTargetException e) {
            throw e.getCause();
        }
    }

    /** True to swallow the event. */
    private boolean onTouch(MotionEvent ev) {
        int action = ev.getActionMasked();
        if (swallowing) {
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                swallowing = false;
            }
            return true;
        }
        switch (action) {
            case MotionEvent.ACTION_POINTER_DOWN:
                handler.removeCallbacks(press);
                if (ev.getPointerCount() == 2 && host.playerBounds(bounds)
                        && bounds.contains(ev.getX(0), ev.getY(0))
                        && bounds.contains(ev.getX(1), ev.getY(1))) {
                    start[0] = ev.getX(0);
                    start[1] = ev.getY(0);
                    start[2] = ev.getX(1);
                    start[3] = ev.getY(1);
                    handler.postDelayed(press, PRESS_MS);
                }
                break;
            case MotionEvent.ACTION_MOVE:
                if (ev.getPointerCount() == 2
                        && (Math.hypot(ev.getX(0) - start[0], ev.getY(0) - start[1]) > slop
                        || Math.hypot(ev.getX(1) - start[2], ev.getY(1) - start[3]) > slop)) {
                    handler.removeCallbacks(press);
                }
                break;
            case MotionEvent.ACTION_POINTER_UP:
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                handler.removeCallbacks(press);
                break;
            default:
                break;
        }
        return false;
    }
}
