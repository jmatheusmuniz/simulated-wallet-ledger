export function formatBrlCents(cents: number): string {
  const safeCents = Math.trunc(cents);
  const sign = safeCents < 0 ? '− ' : '';
  const abs = Math.abs(safeCents);
  const whole = Math.trunc(abs / 100);
  const fraction = String(abs % 100).padStart(2, '0');
  const grouped = String(whole).replace(/\B(?=(\d{3})+(?!\d))/g, '.');
  return `${sign}R$ ${grouped},${fraction}`;
}

export function formatFictitiousBrl(cents: number): string {
  return `${formatBrlCents(cents)} fictícios`;
}

export function formatSignedBrl(cents: number): string {
  const safeCents = Math.trunc(cents);
  if (safeCents > 0) {
    return `+ ${formatBrlCents(safeCents)}`;
  }
  return formatBrlCents(safeCents);
}

const textEncoder = new TextEncoder();

export function utf8ByteLength(value: string): number {
  return textEncoder.encode(value).length;
}

const brlPattern = /^([1-9]\d{0,2}(?:\.\d{3})+|\d+)(?:,(\d{1,2}))?$/;
const maxSafeBigInt = BigInt(Number.MAX_SAFE_INTEGER);

/**
 * Parses a positive pt-BR BRL amount into integer cents without floating-point math.
 */
export function parseBrlToCents(raw: string): number | null {
  const cleaned = raw
    .trim()
    .replace(/^r\$\s*/i, '')
    .trim();
  const match = brlPattern.exec(cleaned);
  if (!match) {
    return null;
  }
  const whole = match[1].replace(/\./g, '');
  const fraction = (match[2] ?? '').padEnd(2, '0');
  const cents = BigInt(whole) * 100n + BigInt(fraction);
  if (cents <= 0n || cents > maxSafeBigInt) {
    return null;
  }
  return Number(cents);
}

const ptBrDateTime = new Intl.DateTimeFormat('pt-BR', {
  day: '2-digit',
  month: '2-digit',
  year: 'numeric',
  hour: '2-digit',
  minute: '2-digit',
});

export function formatDateTimePtBr(iso: string): string {
  return ptBrDateTime.format(new Date(iso)).replace(',', '');
}

const uuidPattern = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

export function isUuid(value: string): boolean {
  return uuidPattern.test(value.trim());
}
