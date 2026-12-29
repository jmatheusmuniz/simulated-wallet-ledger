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

export interface ProblemDetail {
  type?: string;
  title?: string;
  status?: number;
  detail?: string;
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
