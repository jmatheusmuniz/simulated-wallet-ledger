package io.github.jmatheusmuniz.ledger.wallet;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

final class RequestHash {

    private static final HexFormat HEX = HexFormat.of();

    private RequestHash() {
    }

    static String sha256Hex(
            long fromAccountId,
            long toAccountId,
            long amountCents,
            String normalizedDescription
    ) {
        String encodedDescription = normalizedDescription == null
                ? "-"
                : normalizedDescription.length() + ":" + normalizedDescription;
        String canonical = "v1:" + fromAccountId + ":" + toAccountId + ":" + amountCents + ":" + encodedDescription;
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HEX.formatHex(digest.digest(canonical.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 algorithm unavailable", ex);
        }
    }
}
