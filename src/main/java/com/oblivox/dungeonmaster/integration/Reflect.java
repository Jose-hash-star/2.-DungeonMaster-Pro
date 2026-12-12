package com.oblivox.dungeonmaster.integration;

import java.lang.reflect.Method;

/** Utilidades de reflexión: las integraciones opcionales no se enlazan en tiempo de compilación. */
final class Reflect {
    private Reflect() {}

    static Object call(Object target, String method, Class<?>[] types, Object... args) throws Exception {
        Method m = target.getClass().getMethod(method, types);
        return m.invoke(target, args);
    }

    static Object callStatic(String cls, String method, Class<?>[] types, Object... args) throws Exception {
        Method m = Class.forName(cls).getMethod(method, types);
        return m.invoke(null, args);
    }
}
