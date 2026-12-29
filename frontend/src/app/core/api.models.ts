export interface UserProfile {
  handle: string;
  displayName: string;
  balanceCents: number;
  demo: boolean;
}

export interface StatementEntry {
  entryId: number;
  transactionId: string;
  kind: 'INITIAL_CREDIT' | 'TRANSFER';
  counterpartyHandle: string;
  counterpartyDisplayName: string | null;
  amountCents: number;
  balanceAfterCents: number;
  description: string | null;
  createdAt: string;
}

export interface StatementPage {
  items: StatementEntry[];
  nextBefore: number | null;
  hasMore: boolean;
}

export interface SignUpPayload {
  handle: string;
  displayName?: string;
  password: string;
}

export interface SignInPayload {
  handle: string;
  password: string;
}

export interface ContactView {
  handle: string;
  displayName: string;
}

export interface CreateTransferPayload {
  toHandle: string;
  amountCents: number;
  description?: string;
}

export interface TransferResponse {
  transactionId: string;
  fromHandle: string;
  toHandle: string;
  amountCents: number;
  description: string | null;
  balanceAfterCents: number;
  createdAt: string;
}

export interface TransferReceiptView {
  transactionId: string;
  fromHandle: string;
  fromDisplayName: string | null;
  toHandle: string;
  toDisplayName: string | null;
  amountCents: number;
  description: string | null;
  balanceAfterCents: number;
  createdAt: string;
}

export interface AuditSummary {
  reconciliationId: number;
  executedAt: string;
  accounts: number;
  transactions: number;
  mismatchedAccounts: number;
  unbalancedTransactions: number;
  totalCents: number;
  healthy: boolean;
}
