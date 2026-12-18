package com.ucost;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.servlet.http.HttpServletRequest;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.*;
import java.util.*;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;

/** Calls the real servlet on a new per-test in-memory H2 database; no production data or network. */
class ProductLinkProtocolTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String OLD = ProductLinksTest.OLD, NEW = ProductLinksTest.NEW;
    private TransactionTest db;
    private ApiServlet api;

    @BeforeEach
    void open() throws Exception {
        ReplicatedTransaction.clear();
        db = new TransactionTest();
        db.setup();
        api = db.api(db::open);
    }

    @AfterEach
    void clear() {
        ReplicatedTransaction.clear();
    }

    private ObjectNode payload() {
        return ProductLinksTest.payload();
    }

    private HttpFixture.Response save(long user, long revision, String op, ObjectNode p)
            throws Exception {
        return db.save(api, user, revision, op, JSON.writeValueAsString(p));
    }

    private HttpFixture.Response read(long user) throws Exception {
        HttpFixture.Response r = new HttpFixture.Response();
        api.doGet(new HttpFixture.Request("/data", new HttpFixture.Session(user)).value, r.value);
        return r;
    }

    private HttpFixture.Response status(long user, String op) throws Exception {
        HttpFixture.Request base =
                new HttpFixture.Request("/operations", new HttpFixture.Session(user));
        HttpServletRequest request =
                (HttpServletRequest)
                        Proxy.newProxyInstance(
                                getClass().getClassLoader(),
                                new Class<?>[] {HttpServletRequest.class},
                                (p, m, args) -> {
                                    if (m.getName().equals("getParameter")
                                            && "operationId".equals(args[0])) return op;
                                    try {
                                        return m.invoke(base.value, args);
                                    } catch (java.lang.reflect.InvocationTargetException e) {
                                        throw e.getCause();
                                    }
                                });
        HttpFixture.Response r = new HttpFixture.Response();
        api.doGet(request, r.value);
        return r;
    }

    private long count(String table) throws Exception {
        try (Connection c = db.open();
                Statement s = c.createStatement();
                ResultSet r = s.executeQuery("SELECT COUNT(*) FROM " + table)) {
            r.next();
            return r.getLong(1);
        }
    }

    private JsonNode stored(long user) throws Exception {
        try (Connection c = db.open();
                PreparedStatement p =
                        c.prepareStatement("SELECT payload FROM snapshots WHERE user_id=?")) {
            p.setLong(1, user);
            try (ResultSet r = p.executeQuery()) {
                assertTrue(r.next());
                return JSON.readTree(r.getString(1));
            }
        }
    }

    private JsonNode canonical(JsonNode value) {
        if (value.isObject()) {
            ObjectNode out = JSON.createObjectNode();
            TreeMap<String, JsonNode> fields = new TreeMap<>();
            value.fields().forEachRemaining(e -> fields.put(e.getKey(), e.getValue()));
            fields.forEach((key, item) -> out.set(key, canonical(item)));
            return out;
        }
        if (value.isArray()) {
            ArrayNode out = JSON.createArrayNode();
            value.forEach(item -> out.add(canonical(item)));
            return out;
        }
        return value;
    }

    private String requestHash(long revision, ObjectNode p) throws Exception {
        byte[] bytes =
                ("snapshot.save\n" + revision + "\n" + JSON.writeValueAsString(canonical(p)))
                        .getBytes(StandardCharsets.UTF_8);
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }

    private void seedLegacy(ObjectNode p, String op) throws Exception {
        String result =
                JSON.createObjectNode()
                        .put("message", "original result")
                        .put("revision", 1)
                        .put("operationId", op)
                        .toString();
        try (Connection c = db.open()) {
            try (PreparedStatement q =
                    c.prepareStatement(
                            "INSERT INTO snapshots(user_id,user_shard,user_generation,revision,payload) VALUES(1,1,?,1,?)")) {
                q.setString(1, new UUID(0, 1).toString());
                q.setString(2, p.toString());
                q.executeUpdate();
            }
            try (PreparedStatement q =
                    c.prepareStatement(
                            "INSERT INTO ucost_operations(user_id,user_shard,user_generation,operation_id,request_hash,result_json) VALUES(1,1,?,?,?,?)")) {
                q.setString(1, new UUID(0, 1).toString());
                q.setString(2, op);
                q.setString(3, requestHash(0, p));
                q.setString(4, result);
                q.executeUpdate();
            }
        }
    }

    @Test
    void validOrphansAndReusedCodesRoundTripWithoutRetargeting() throws Exception {
        ObjectNode original = payload();
        original.withArray("products").addObject().put("id", "REUSED").put("productRef", OLD);
        for (String field : List.of("materials", "labor", "extras"))
            original.withArray(field).addObject().put("product", "REUSED").put("productRef", OLD);
        assertEquals(200, save(1, 0, UUID.randomUUID().toString(), original).status);
        ObjectNode replaced = original.deepCopy();
        ((ObjectNode) replaced.withArray("products").get(0)).put("productRef", NEW);
        replaced.withArray("materials").addObject().put("product", "REUSED").put("productRef", "");
        assertEquals(200, save(1, 1, UUID.randomUUID().toString(), replaced).status);
        HttpFixture.Response read = read(1);
        assertEquals(200, read.status);
        JsonNode data = read.json().path("data");
        assertEquals(replaced, data);
        assertEquals(NEW, data.path("products").get(0).path("productRef").asText());
        for (String field : List.of("materials", "labor", "extras")) {
            assertEquals(OLD, data.path(field).get(0).path("productRef").asText());
            assertEquals("REUSED", data.path(field).get(0).path("product").asText());
        }
        assertEquals("", data.path("materials").get(1).path("productRef").asText());
        assertEquals(2, count("ucost_operations"));
    }

    @Test
    void invalidLinksAndUnknownVersionsNeverAlterSnapshotOrReceipt() throws Exception {
        ObjectNode initial = payload();
        assertEquals(200, save(1, 0, UUID.randomUUID().toString(), initial).status);
        List<ObjectNode> invalid = new ArrayList<>();
        ObjectNode duplicate = payload();
        duplicate.withArray("products").addObject().put("productRef", OLD);
        duplicate.withArray("products").addObject().put("productRef", OLD);
        invalid.add(duplicate);
        ObjectNode missing = payload();
        missing.withArray("products").addObject().put("id", "x");
        invalid.add(missing);
        ObjectNode wrong = payload();
        wrong.withArray("materials").addObject().put("productRef", 42);
        invalid.add(wrong);
        ObjectNode missingDetail = payload();
        missingDetail.withArray("extras").addObject().put("product", "x");
        invalid.add(missingDetail);
        for (ObjectNode value : invalid) {
            String op = UUID.randomUUID().toString();
            HttpFixture.Response result = save(1, 1, op, value);
            assertEquals(400, result.status);
            assertEquals("PRODUCT_LINKS_INVALID", result.json().path("code").asText());
            assertEquals("NOT_STARTED", result.json().path("dispatchState").asText());
            assertEquals(op, result.json().path("operationId").asText());
        }
        for (int version : new int[] {0, 2}) {
            ObjectNode value = payload();
            value.with("meta").put("productLinksVersion", version);
            HttpFixture.Response result = save(1, 1, UUID.randomUUID().toString(), value);
            assertEquals(409, result.status);
            assertEquals("PRODUCT_LINKS_UPGRADE_REQUIRED", result.json().path("code").asText());
            assertEquals("NOT_STARTED", result.json().path("dispatchState").asText());
        }
        assertEquals(initial, stored(1));
        assertEquals(1, read(1).json().path("revision").asInt());
        assertEquals(1, count("snapshots"));
        assertEquals(1, count("ucost_operations"));
    }

    @Test
    void committedLegacyOperationCanReplayAndQueryButNewLegacyWritesAreNotStarted()
            throws Exception {
        ObjectNode legacy = payload();
        legacy.with("meta").remove("productLinksVersion");
        legacy.with("meta").put("z", 1).put("a", 2);
        legacy.withArray("products").addObject().put("id", "legacy");
        String op = UUID.randomUUID().toString();
        seedLegacy(legacy, op);
        ObjectNode reordered = legacy.deepCopy();
        reordered.with("meta").removeAll();
        reordered.with("meta").put("a", 2).put("z", 1);
        assertEquals(requestHash(0, legacy), requestHash(0, reordered));
        HttpFixture.Response replay = save(1, 0, op, reordered);
        assertEquals(200, replay.status);
        assertEquals(op, replay.json().path("operationId").asText());
        assertEquals("original result", replay.json().path("message").asText());
        HttpFixture.Response query = status(1, op);
        assertEquals(200, query.status);
        assertEquals("COMPLETED", query.json().path("state").asText());
        assertEquals(op, query.json().path("result").path("operationId").asText());
        ObjectNode changed = legacy.deepCopy();
        changed.with("meta").put("different", true);
        assertEquals(409, save(1, 0, op, changed).status);
        String newOp = UUID.randomUUID().toString();
        HttpFixture.Response refused = save(1, 1, newOp, legacy);
        assertEquals(409, refused.status);
        assertEquals("PRODUCT_LINKS_UPGRADE_REQUIRED", refused.json().path("code").asText());
        assertEquals("NOT_STARTED", refused.json().path("dispatchState").asText());
        assertEquals(newOp, refused.json().path("operationId").asText());
        assertEquals(legacy, stored(1));
        assertEquals(legacy, read(1).json().path("data"));
        assertEquals("COMPLETED", status(1, op).json().path("state").asText());
        assertEquals(
                "original result", status(1, op).json().path("result").path("message").asText());
        assertEquals(1, count("snapshots"));
        assertEquals(1, count("ucost_operations"));
    }

    @Test
    void staleRevisionCannotOverwriteAndTwoUsersRemainIsolated() throws Exception {
        ObjectNode one = payload(), two = payload();
        one.withArray("products").addObject().put("id", "REUSED").put("productRef", OLD);
        two.withArray("products").addObject().put("id", "REUSED").put("productRef", NEW);
        String first = UUID.randomUUID().toString();
        assertEquals(200, save(1, 0, first, one).status);
        assertEquals(200, save(2, 0, UUID.randomUUID().toString(), two).status);
        ObjectNode changed = one.deepCopy();
        changed.with("meta").put("title", "changed");
        assertEquals(200, save(1, 1, UUID.randomUUID().toString(), changed).status);
        assertEquals(409, save(1, 1, UUID.randomUUID().toString(), one).status);
        assertEquals(changed, read(1).json().path("data"));
        assertEquals(two, read(2).json().path("data"));
        assertEquals("UNKNOWN", status(2, first).json().path("state").asText());
        assertEquals(2, count("snapshots"));
        assertEquals(3, count("ucost_operations"));
    }
}
