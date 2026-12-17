package com.pointproof.core.wallet;

import com.pointproof.core.security.CurrentUser;
import com.pointproof.core.wallet.WalletService.Settings;
import com.pointproof.core.wallet.WalletService.WalletCard;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class WalletController {

    private final WalletService wallet;

    public WalletController(WalletService wallet) {
        this.wallet = wallet;
    }

    public record AddCard(@NotBlank String cardSlug) {
    }

    @GetMapping("/api/v1/me/wallet")
    public List<WalletCard> list() {
        return wallet.list(CurrentUser.id());
    }

    @PostMapping("/api/v1/me/wallet")
    @ResponseStatus(HttpStatus.CREATED)
    public WalletCard add(@Valid @RequestBody AddCard body) {
        return wallet.add(CurrentUser.id(), body.cardSlug());
    }

    /** Replaces all settings of one wallet card; a null field clears it. */
    @PutMapping("/api/v1/me/wallet/{id}")
    public WalletCard update(@PathVariable long id, @RequestBody Settings body) {
        return wallet.update(CurrentUser.id(), id, body);
    }

    @DeleteMapping("/api/v1/me/wallet/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void remove(@PathVariable long id) {
        wallet.remove(CurrentUser.id(), id);
    }
}
