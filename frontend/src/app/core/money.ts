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
