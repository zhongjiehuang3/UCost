package com.ucost;

import java.io.*;
import java.lang.reflect.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import jakarta.servlet.*;
import jakarta.servlet.http.*;

/** Servlet-level tests without database access or a running Tomcat. */
public final class SessionBehaviorTest {
    private static final class Session implements InvocationHandler {
        final Map<String, Object> attrs = new HashMap<>();
        int interval = -1;
        boolean invalidated = false;
        HttpSession proxy =
                (HttpSession)
                        Proxy.newProxyInstance(
                                getClass().getClassLoader(),
                                new Class<?>[] {HttpSession.class},
                                this);

        public Object invoke(Object proxy, Method m, Object[] a) {
            switch (m.getName()) {
                case "getAttribute":
                    return attrs.get(a[0]);
                case "setAttribute":
                    attrs.put((String) a[0], a[1]);
                    return null;
                case "setMaxInactiveInterval":
                    interval = (Integer) a[0];
                    return null;
                case "getMaxInactiveInterval":
                    return interval;
                case "invalidate":
                    invalidated = true;
                    return null;
                default:
                    return defaultValue(m.getReturnType());
            }
        }
    }

    private static final class Request implements InvocationHandler {
        Session session;
        String path, origin = "https://ucost.zhongjiehuang.com", type = "application/json";
        HttpServletRequest proxy =
                (HttpServletRequest)
                        Proxy.newProxyInstance(
                                getClass().getClassLoader(),
                                new Class<?>[] {HttpServletRequest.class},
                                this);

        public Object invoke(Object proxy, Method m, Object[] a) {
            switch (m.getName()) {
                case "getPathInfo":
                    return path;
                case "getSession":
                    if (session == null && (a == null || Boolean.TRUE.equals(a[0])))
                        session = new Session();
                    return session == null ? null : session.proxy;
                case "getHeader":
                    return "Origin".equals(a[0]) ? origin : null;
                case "getContentType":
                    return type;
                default:
                    return defaultValue(m.getReturnType());
            }
        }
    }

    private static final class Response implements InvocationHandler {
        int status = 200;
        Map<String, String> headers = new HashMap<>();
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        HttpServletResponse proxy =
                (HttpServletResponse)
                        Proxy.newProxyInstance(
                                getClass().getClassLoader(),
                                new Class<?>[] {HttpServletResponse.class},
                                this);

        public Object invoke(Object proxy, Method m, Object[] a) {
            switch (m.getName()) {
                case "setStatus":
                    status = (Integer) a[0];
                    return null;
                case "setHeader":
                case "addHeader":
                    headers.put((String) a[0], (String) a[1]);
                    return null;
                case "getOutputStream":
                    return new ServletOutputStream() {
                        public boolean isReady() {
                            return true;
                        }

                        public void setWriteListener(WriteListener w) {}

                        public void write(int b) {
                            body.write(b);
                        }
                    };
                default:
                    return defaultValue(m.getReturnType());
            }
        }
    }

    private static Object defaultValue(Class<?> type) {
        if (!type.isPrimitive()) return null;
        if (type == boolean.class) return false;
        if (type == int.class) return 0;
        if (type == long.class) return 0L;
        return null;
    }

    private static void check(boolean ok, String detail) {
        if (!ok) throw new AssertionError(detail);
    }

    public static void main(String[] args) throws Exception {
        ApiServlet api = new ApiServlet();
        Request req = new Request();
        Response res = new Response();
        req.path = "/session";
        api.doGet(req.proxy, res.proxy);
        check(res.status == 200, "session status");
        check(req.session.interval == 600, "session must expire after 600 seconds of inactivity");
        com.fasterxml.jackson.databind.JsonNode responseJson =
                new com.fasterxml.jackson.databind.ObjectMapper().readTree(res.body.toByteArray());
        check(
                responseJson.size() == 2
                        && responseJson.has("csrf")
                        && responseJson.has("username"),
                "session duration must not be disclosed");
        Request rejected = new Request();
        rejected.session = new Session();
        rejected.path = "/cookie/disable";
        rejected.origin = "https://example.invalid";
        Response bad = new Response();
        api.doPost(rejected.proxy, bad.proxy);
        check(bad.status == 403 && !rejected.session.invalidated, "cross-origin rejection");
        Request disabled = new Request();
        disabled.session = new Session();
        disabled.path = "/cookie/disable";
        Response clear = new Response();
        api.doPost(disabled.proxy, clear.proxy);
        check(clear.status == 200 && disabled.session.invalidated, "disable invalidates session");
        String cookie = clear.headers.get("Set-Cookie");
        check(
                cookie != null
                        && cookie.contains("Max-Age=0")
                        && cookie.contains("Secure")
                        && cookie.contains("HttpOnly")
                        && cookie.contains("SameSite=Strict"),
                "cookie removal flags");
        Request expired = new Request();
        expired.path = "/data";
        Response noSession = new Response();
        api.doPost(expired.proxy, noSession.proxy);
        check(noSession.status == 401, "expired session rejected");
        System.out.println(
                "PASS: server timeout, origin guard, cookie revocation and expired-session response");
    }
}
