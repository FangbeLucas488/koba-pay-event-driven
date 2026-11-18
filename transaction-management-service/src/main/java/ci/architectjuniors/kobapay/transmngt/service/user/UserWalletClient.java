package ci.architectjuniors.kobapay.transmngt.service.user;

import ci.architectjuniors.kobapay.transmngt.model.dto.WalletView;

public interface UserWalletClient {

    WalletView getWallet(Long walletId);

    WalletView getWalletByUserId(Long userId);

    WalletView getWalletByPhoneNumber(String phoneNumber);
}
