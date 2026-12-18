package com.ucost;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.HashSet;
import java.util.Set;

/** Small JSON protocol gate; never changes a snapshot or guesses historical ownership. */
final class ProductLinks {
    private ProductLinks() {}

    enum Check {
        VALID,
        UPGRADE_REQUIRED,
        INVALID
    }

    static boolean uuid(JsonNode value) {
        return value != null
                && value.isTextual()
                && value.textValue()
                        .matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");
    }

    static Check check(JsonNode payload) {
        JsonNode version = payload.path("meta").path("productLinksVersion");
        if (!version.isIntegralNumber() || !version.canConvertToInt() || version.intValue() != 1)
            return Check.UPGRADE_REQUIRED;
        Set<String> identities = new HashSet<>();
        for (JsonNode product : payload.path("products")) {
            if (!product.isObject()
                    || !uuid(product.get("productRef"))
                    || !identities.add(product.path("productRef").textValue()))
                return Check.INVALID;
        }
        for (String name : new String[] {"materials", "labor", "extras"}) {
            for (JsonNode row : payload.path(name)) {
                if (!row.isObject()) return Check.INVALID;
                JsonNode ref = row.get("productRef");
                // An orphan remains stored. Its former identity must never be replaced by a code
                // match.
                if (ref == null || !ref.isTextual() || (!ref.textValue().isEmpty() && !uuid(ref)))
                    return Check.INVALID;
            }
        }
        return Check.VALID;
    }
}
