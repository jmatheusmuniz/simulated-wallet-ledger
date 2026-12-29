package io.github.jmatheusmuniz.ledger.identity;

import java.io.Serial;
import java.io.Serializable;
import java.security.Principal;
import java.util.UUID;

public record AuthenticatedUser(UUID userId, long accountId, String handle)
        implements Principal, Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @Override
    public String getName() {
        return handle;
    }
}
