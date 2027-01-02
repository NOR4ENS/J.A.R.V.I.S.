package android.os;
public final class Handler {
    public Handler(Looper loop) {}
    public void post(Runnable fn) { fn.run(); }
}
