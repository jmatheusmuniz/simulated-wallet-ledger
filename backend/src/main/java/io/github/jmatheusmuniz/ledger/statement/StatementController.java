package io.github.jmatheusmuniz.ledger.statement;

import io.github.jmatheusmuniz.ledger.identity.AuthenticatedUser;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/statement")
public class StatementController {

    private final StatementService statementService;

    public StatementController(StatementService statementService) {
        this.statementService = statementService;
    }

    @GetMapping
    public StatementPage getStatement(
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            @RequestParam(required = false) Long before,
            @RequestParam(required = false) Integer limit
    ) {
        return statementService.getStatement(currentUser.accountId(), before, limit);
    }
}
