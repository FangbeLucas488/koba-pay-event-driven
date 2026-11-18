export type TransactionType = 'DEPOSIT' | 'WITHDRAWAL';
export type TransactionStatus = 'PENDING' | 'SUCCESS' | 'FAILED';

/** The other party of a transfer. */
export interface TransactionCounterparty {
  userId: number;
  lastName: string;
  firstName: string;
  phoneNumber: string;
}

export interface Transaction {
  id: number;
  /** UUID public reference. */
  reference: string;
  type: TransactionType;
  status: TransactionStatus;
  amount: number;
  /** Wallet balance right after the transaction was applied. */
  balanceAfter: number | null;
  /** Reason provided by wallet processing when the movement fails. */
  failureReason?: string | null;
  /** May be unknown until asynchronous wallet processing resolves a user or transfer. */
  walletId: number | null;
  /** Free-text label (operator for Mobile Money, optional note for a transfer). */
  description: string | null;
  /** Set only for a transfer: who is on the other side. Null for a deposit or withdrawal. */
  counterparty: TransactionCounterparty | null;
  /** Shared by the two legs of a transfer. Null for a deposit or withdrawal. */
  transferReference: string | null;
  /** ISO-8601 date. Set once the transfer this transaction belongs to has been reversed. */
  reversedAt: string | null;
  /** Set only on transactions created by a reversal: reference of the transfer they cancel. */
  reversalOfTransferReference: string | null;
  /** ISO-8601 date string. */
  createdAt: string;
  /** Owner snapshot; null until asynchronous wallet processing resolves the wallet. */
  ownerName: string | null;
}

/** Payload of a deposit or withdrawal on the authenticated user's wallet. */
export interface MyTransactionPayload {
  type: TransactionType;
  amount: number;
  description?: string;
}

/** Payload of a back-office transaction. */
export interface AdminTransactionPayload {
  walletId: number;
  type: TransactionType;
  amount: number;
  description?: string;
}

/** Payload of a transfer to another KobaPay user (the sender is the authenticated user). */
export interface TransferPayload {
  /** Ivorian number, `+225` / `00225` prefix optional. */
  recipientPhoneNumber: string;
  /** Integer amount in FCFA (XOF has no cents). */
  amount: number;
}
