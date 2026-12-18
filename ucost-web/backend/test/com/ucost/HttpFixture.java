package com.ucost;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.*;
import java.lang.reflect.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import jakarta.servlet.*;
import jakarta.servlet.http.*;

final class HttpFixture {
    private static final ObjectMapper JSON = new ObjectMapper();

    static final class Session implements InvocationHandler {
        final Map<String, Object> attributes = new HashMap<>();
        long lastAccessed = System.currentTimeMillis();
        boolean invalidated;
        final HttpSession value =
                (HttpSession)
                        Proxy.newProxyInstance(
                                getClass().getClassLoader(),
                                new Class<?>[] {HttpSession.class},
                                this);

        Session() {
            attributes.put("csrf", "test-csrf");
        }

        Session(long user) {
            this();
            attributes.put("uid", user);
            attributes.put("version", 1L);
            attributes.put("shard", 1);
            attributes.put("generation", new UUID(0, user).toString());
        }

        public Object invoke(Object proxy, Method method, Object[] args) {
            return switch (method.getName()) {
                case "getAttribute" -> attributes.get(args[0]);
                case "getLastAccessedTime" -> lastAccessed;
                case "setAttribute" -> {
                    attributes.put((String) args[0], args[1]);
                    yield null;
                }
                case "invalidate" -> {
                    invalidated = true;
                    attributes.clear();
                    yield null;
                }
                default -> empty(method.getReturnType());
            };
        }
    }

    static final class Request implements InvocationHandler {
        Session session;
        String path,
                origin = ServerConfiguration.DEFAULT_ORIGIN,
                generationOverride,
                servletPath = "/api",
                authorization,
                method = "GET";
        byte[] body = "{}".getBytes(StandardCharsets.UTF_8);
        int sessionsCreated;
        final HttpServletRequest value =
                (HttpServletRequest)
                        Proxy.newProxyInstance(
                                getClass().getClassLoader(),
                                new Class<?>[] {HttpServletRequest.class},
                                this);

        Request(String path, Session session) {
            this.path = path;
            this.session = session;
        }

        Request json(String json) {
            body = json.getBytes(StandardCharsets.UTF_8);
            return this;
        }

        public Object invoke(Object proxy, Method method, Object[] args) {
            return switch (method.getName()) {
                case "getMethod" -> this.method;
                case "getPathInfo" -> path;
                case "getServletPath" -> servletPath;
                case "getSession" -> {
                    if (session != null && session.invalidated) session = null;
                    if (session == null && (args == null || Boolean.TRUE.equals(args[0]))) {
                        session = new Session();
                        sessionsCreated++;
                    }
                    yield session == null ? null : session.value;
                }
                case "getHeader" ->
                        switch ((String) args[0]) {
                            case "Origin" -> origin;
                            case "Authorization" -> authorization;
                            case "X-CSRF-Token" ->
                                    session == null ? null : session.attributes.get("csrf");
                            case "X-UCost-User-Generation" ->
                                    generationOverride != null
                                            ? generationOverride
                                            : session == null
                                                    ? null
                                                    : session.attributes.get("generation");
                            default -> null;
                        };
                case "getContentType" -> "application/json";
                case "getContentLengthLong" -> (long) body.length;
                case "getInputStream" -> {
                    ByteArrayInputStream stream = new ByteArrayInputStream(body);
                    yield new ServletInputStream() {
                        public boolean isFinished() {
                            return stream.available() == 0;
                        }

                        public boolean isReady() {
                            return true;
                        }

                        public void setReadListener(ReadListener listener) {}

                        public int read() {
                            return stream.read();
                        }
                    };
                }
                default -> empty(method.getReturnType());
            };
        }
    }

    static final class Response implements InvocationHandler {
        int status = 200;
        boolean failWrites;
        final Map<String, String> headers = new HashMap<>();
        final ByteArrayOutputStream body = new ByteArrayOutputStream();
        final HttpServletResponse value =
                (HttpServletResponse)
                        Proxy.newProxyInstance(
                                getClass().getClassLoader(),
                                new Class<?>[] {HttpServletResponse.class},
                                this);

        JsonNode json() throws IOException {
            return JSON.readTree(body.toByteArray());
        }

        public Object invoke(Object proxy, Method method, Object[] args) {
            return switch (method.getName()) {
                case "setStatus" -> {
                    status = (Integer) args[0];
                    yield null;
                }
                case "setHeader", "addHeader" -> {
                    headers.put((String) args[0], (String) args[1]);
                    yield null;
                }
                case "getOutputStream" ->
                        new ServletOutputStream() {
                            public boolean isReady() {
                                return true;
                            }

                            public void setWriteListener(WriteListener listener) {}

                            public void write(int value) throws IOException {
                                if (failWrites) throw new IOException("Simulated connection loss");
                                body.write(value);
                            }
                        };
                default -> empty(method.getReturnType());
            };
        }
    }

    private static Object empty(Class<?> type) {
        if (type == boolean.class) return false;
        if (type == long.class) return 0L;
        if (type == int.class) return 0;
        return null;
    }
}
