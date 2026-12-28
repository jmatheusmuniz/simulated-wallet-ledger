package io.github.jmatheusmuniz.ledger.wallet;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RequestHashTest {

    @Test
    void returnsLowercaseSha256HexAndIsDeterministic() {
        String first = RequestHash.sha256Hex(1L, 2L, 5000L, "lunch");
        String second = RequestHash.sha256Hex(1L, 2L, 5000L, "lunch");

        assertEquals(64, first.length());
        assertTrue(first.matches("^[0-9a-f]{64}$"));
        assertEquals(first, second);
    }

    @Test
    void changesWhenAnyFieldChanges() {
        String base = RequestHash.sha256Hex(1L, 2L, 5000L, "lunch");

        assertNotEquals(base, RequestHash.sha256Hex(3L, 2L, 5000L, "lunch"));
        assertNotEquals(base, RequestHash.sha256Hex(1L, 3L, 5000L, "lunch"));
        assertNotEquals(base, RequestHash.sha256Hex(1L, 2L, 5001L, "lunch"));
        assertNotEquals(base, RequestHash.sha256Hex(1L, 2L, 5000L, "dinner"));
    }

    @Test
    void avoidsDelimiterAndNullCollisions() {
        assertNotEquals(
                RequestHash.sha256Hex(12L, 3L, 100L, "x"),
                RequestHash.sha256Hex(1L, 23L, 100L, "x")
        );
        assertNotEquals(
                RequestHash.sha256Hex(1L, 2L, 100L, null),
                RequestHash.sha256Hex(1L, 2L, 100L, "")
        );
        assertNotEquals(
                RequestHash.sha256Hex(1L, 2L, 100L, null),
                RequestHash.sha256Hex(1L, 2L, 100L, "-")
        );
    }
}
