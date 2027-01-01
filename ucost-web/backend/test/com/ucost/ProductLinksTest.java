package com.ucost;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Protocol validation uses isolated synthetic JSON and never rewrites link identities. */
class ProductLinksTest {
    static final ObjectMapper JSON = new ObjectMapper();
    static final String OLD = "11111111-1111-4111-8111-111111111111";
    static final String NEW = "22222222-2222-4222-8222-222222222222";

    static ObjectNode payload() {
        ObjectNode snapshot = JSON.createObjectNode();
        snapshot.putObject("meta").put("productLinksVersion", 1);
        for (String collection : new String[] {"products", "materials", "labor", "extras", "pools"}) {
            snapshot.putArray(collection);
        }
        return snapshot;
    }

    static ObjectNode linked() {
        ObjectNode snapshot = payload();
        snapshot.withArray("products").addObject().put("id", "SAME").put("productRef", NEW);
        for (String collection : new String[] {"materials", "labor", "extras"}) {
            snapshot.withArray(collection).addObject().put("product", "SAME").put("productRef", OLD);
        }
        snapshot.withArray("materials").addObject().put("product", "SAME").put("productRef", "");
        return snapshot;
    }

    @Test
    void currentProtocolAcceptsDistinctProductAndOrphanReferencesWithoutChangingAnyValue() {
        ObjectNode snapshot = linked();
        ObjectNode before = snapshot.deepCopy();

        assertEquals(ProductLinks.Check.VALID, ProductLinks.check(snapshot));
        assertEquals(before, snapshot);
        assertEquals(OLD, snapshot.path("materials").get(0).path("productRef").asText());
        assertEquals("", snapshot.path("materials").get(1).path("productRef").asText());
    }

    @Test
    void duplicateMissingMalformedAndNonStringReferencesAreRejected() {
        ObjectNode duplicate = linked();
        duplicate.withArray("products").addObject().put("productRef", NEW);
        assertEquals(ProductLinks.Check.INVALID, ProductLinks.check(duplicate));

        ObjectNode missingProduct = payload();
        missingProduct.withArray("products").addObject().put("id", "SAME");
        assertEquals(ProductLinks.Check.INVALID, ProductLinks.check(missingProduct));

        ObjectNode numberProduct = payload();
        numberProduct.withArray("products").addObject().put("productRef", 7);
        assertEquals(ProductLinks.Check.INVALID, ProductLinks.check(numberProduct));

        ObjectNode nullProduct = payload();
        nullProduct.withArray("products").addObject().putNull("productRef");
        assertEquals(ProductLinks.Check.INVALID, ProductLinks.check(nullProduct));

        for (String field : new String[] {"materials", "labor", "extras"}) {
            ObjectNode missing = payload();
            missing.withArray(field).addObject().put("product", "SAME");
            assertEquals(ProductLinks.Check.INVALID, ProductLinks.check(missing), field);

            ObjectNode nonString = payload();
            nonString.withArray(field).addObject().put("productRef", false);
            assertEquals(ProductLinks.Check.INVALID, ProductLinks.check(nonString), field);

            ObjectNode invalid = payload();
            invalid.withArray(field)
                    .addObject()
                    .put("productRef", UUID.randomUUID().toString().toUpperCase());
            assertEquals(ProductLinks.Check.INVALID, ProductLinks.check(invalid), field);
        }

        ObjectNode invalidProduct = payload();
        invalidProduct.withArray("products").addObject().put("productRef", "");
        assertEquals(ProductLinks.Check.INVALID, ProductLinks.check(invalidProduct));
    }

    @Test
    void legacyUnknownAndNonIntegralVersionsRequireUpgrade() {
        for (Object value : new Object[] {0, 2, "1"}) {
            ObjectNode snapshot = payload();
            if (value instanceof Integer version) {
                snapshot.with("meta").put("productLinksVersion", version);
            } else {
                snapshot.with("meta").put("productLinksVersion", (String) value);
            }
            assertEquals(ProductLinks.Check.UPGRADE_REQUIRED, ProductLinks.check(snapshot));
        }

        ObjectNode missing = payload();
        missing.with("meta").remove("productLinksVersion");
        assertEquals(ProductLinks.Check.UPGRADE_REQUIRED, ProductLinks.check(missing));
    }
}
