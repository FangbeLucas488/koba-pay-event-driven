package ci.architectjuniors.kobapay.common.event;

public record WalletSnapshot(
        Long id,
        Long userId,
        String ownerFirstName,
        String ownerLastName,
        String ownerPhoneNumber
) {
}
