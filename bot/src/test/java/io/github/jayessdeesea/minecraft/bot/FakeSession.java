package io.github.jayessdeesea.minecraft.bot;

import io.github.jayessdeesea.minecraft.protocol.PlaySession;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.OptionalInt;

/**
 * A test's fake {@link PlaySession}, from a handler that answers what the test cares about and null for the rest. A
 * block act - a method returning an {@code int}, its sequence - the handler answers null for is sent under the next
 * sequence, from 1, where a bare proxy would throw unboxing it.
 */
public final class FakeSession {

    private FakeSession() {
    }

    /**
     * A session whose server has processed every block act by the time it is asked ({@code acknowledged} is never the
     * handler's, nor a cell's watch): its handler's answers to an act come by the soldier's next tick, as the fakes' do, and an act that
     * changed nothing by then is refused.
     */
    public static PlaySession proxy(InvocationHandler handler) {
        int[] sent = {0};
        return (PlaySession) Proxy.newProxyInstance(PlaySession.class.getClassLoader(), new Class<?>[]{PlaySession.class}, (proxy, method, args) -> {
            if (method.getName().equals("acknowledged")) {
                return sent[0];
            }
            if (watching(method.getName())) {
                return method.getName().equals("seen") ? OptionalInt.empty() : null;
            }
            Object answer = handler.invoke(proxy, method, args);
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
                watching(method.getName()) ? method.getName().equals("seen") ? OptionalInt.empty() : null : handler.invoke(proxy, method, args));
    }

    /**
     * Whether the method is a cell's watch ({@link PlaySession#watch}, {@code seen}, {@code unwatch}): never the
     * handler's. The fake's server sends no updates of its own connection, so nothing is seen, and an answer reads the
     * test's world.
     */
    private static boolean watching(String method) {
        return method.equals("watch") || method.equals("seen") || method.equals("unwatch");
    }
}
