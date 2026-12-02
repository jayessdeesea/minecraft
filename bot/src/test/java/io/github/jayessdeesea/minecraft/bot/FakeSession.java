package io.github.jayessdeesea.minecraft.bot;

import io.github.jayessdeesea.minecraft.protocol.PlaySession;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.OptionalInt;
import java.util.Set;

/**
 * A test's fake {@link PlaySession}, from a handler that answers what the test cares about and null for the rest. A
 * block act - a method returning an {@code int}, its sequence - the handler answers null for is sent under the next
 * sequence, from 1, where a bare proxy would throw unboxing it. {@code clicksSent} answered null is the clicks in the
 * inventory's window the fake has taken; {@code inventoryClickable} answered null, or refused as unexpected, is true - no
 * window open.
 */
public final class FakeSession {

    /** The clicks that may go in the inventory's own window, counted by {@code clicksSent}. */
    private static final Set<String> CLICKS = Set.of("quickMove", "click", "swapWithHotbar", "throwOne", "throwStack");

    private FakeSession() {
    }

    /**
     * A session whose server has processed every block act by the time it is asked ({@code acknowledged} is never the
     * handler's, nor a cell's watch): its handler's answers to an act come by the soldier's next tick, as the fakes' do, and an act that
     * changed nothing by then is refused.
     */
    public static PlaySession proxy(InvocationHandler handler) {
        int[] sent = {0};
        int[] clicks = {0};
        return (PlaySession) Proxy.newProxyInstance(PlaySession.class.getClassLoader(), new Class<?>[]{PlaySession.class}, (proxy, method, args) -> {
            if (method.getName().equals("acknowledged")) {
                return sent[0];
            }
            if (watching(method.getName())) {
                return method.getName().equals("seen") ? OptionalInt.empty() : null;
            }
            if (method.getName().equals("inventoryClickable")) {
                return clickable(handler, proxy, method, args);
            }
            Object answer = handler.invoke(proxy, method, args);
            if (CLICKS.contains(method.getName()) && (int) args[0] == 0) {
                clicks[0]++;
            }
            if (method.getName().equals("clicksSent")) {
                return answer == null ? clicks[0] : answer;
            }
            if (method.getReturnType() == int.class) {
                sent[0] = answer == null ? sent[0] + 1 : Math.max(sent[0], (int) answer);
                return answer == null ? sent[0] : answer;
            }
            return answer;
        });
    }

    /** A session whose handler answers {@code acknowledged} too, and each block act's sequence: through {@link FakeAcks}. */
    public static PlaySession acknowledging(InvocationHandler handler) {
        return (PlaySession) Proxy.newProxyInstance(PlaySession.class.getClassLoader(), new Class<?>[]{PlaySession.class}, (proxy, method, args) ->
                watching(method.getName()) ? method.getName().equals("seen") ? OptionalInt.empty() : null
                        : method.getName().equals("inventoryClickable") ? clickable(handler, proxy, method, args) : handler.invoke(proxy, method, args));
    }

    /**
     * Whether the method is a cell's watch ({@link PlaySession#watch}, {@code seen}, {@code unwatch}): never the
     * handler's. The fake's server sends no updates of its own connection, so nothing is seen, and an answer reads the
     * test's world.
     */
    private static boolean watching(String method) {
        return method.equals("watch") || method.equals("seen") || method.equals("unwatch");
    }

    /**
     * Whether the fake's inventory takes clicks: what its handler says, else true - no window open - for a handler that
     * answers null or refuses the call as one it doesn't expect.
     */
    private static Object clickable(InvocationHandler handler, Object proxy, java.lang.reflect.Method method, Object[] args) throws Throwable {
        try {
            Object answer = handler.invoke(proxy, method, args);
            return answer == null ? true : answer;
        } catch (AssertionError unexpected) {
            return true;
        }
    }
}
