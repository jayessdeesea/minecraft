package io.github.jayessdeesea.minecraft.bot;

import io.github.jayessdeesea.minecraft.protocol.PlaySession;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;

/**
 * A test's fake {@link PlaySession}, from a handler that answers what the test cares about and null for the rest. A
 * method returning an {@code int} - a block act's sequence, the acknowledged one - that the handler answers null for
 * answers 0, where a bare proxy would throw unboxing it.
 */
public final class FakeSession {

    private FakeSession() {
    }

    public static PlaySession proxy(InvocationHandler handler) {
        return (PlaySession) Proxy.newProxyInstance(PlaySession.class.getClassLoader(), new Class<?>[]{PlaySession.class}, (proxy, method, args) -> {
            Object answer = handler.invoke(proxy, method, args);
            return answer == null && method.getReturnType() == int.class ? 0 : answer;
        });
    }
}
