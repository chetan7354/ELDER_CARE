package com.carecircle.api.admin;

import com.carecircle.api.admin.OwnerDtos.*;
import com.carecircle.api.identity.CurrentUserService;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/admin")
public class OwnerController {
    private final AccountQueryService accounts;
    private final AccountDeletionService deletion;
    private final CurrentUserService current;

    public OwnerController(AccountQueryService accounts, AccountDeletionService deletion, CurrentUserService current) {
        this.accounts = accounts;
        this.deletion = deletion;
        this.current = current;
    }

    @GetMapping("/overview")
    public Overview overview() {
        return accounts.overview(current.require());
    }

    @GetMapping("/accounts")
    public AccountPage accounts(@RequestParam String kind, @RequestParam(defaultValue = "") String q,
                                @RequestParam(defaultValue = "ALL") String show, @RequestParam(defaultValue = "0") int page) {
        return accounts.list(current.require(), kind, q, show, page);
    }

    @GetMapping("/accounts/{id}/deletion")
    public DeletionPreview preview(@PathVariable UUID id) {
        return deletion.preview(current.require(), id);
    }

    /** POST, not DELETE: the reason and what the owner agreed to travel in the body. */
    @PostMapping("/accounts/{id}/deletion")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID id, @Valid @RequestBody DeleteAccountRequest req) {
        deletion.delete(current.require(), id, req);
    }
}
