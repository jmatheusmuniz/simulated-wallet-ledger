import { describe, expect, it } from 'vitest';
import {
  formatBrlCents,
  formatDateTimePtBr,
  formatFictitiousBrl,
  formatSignedBrl,
  isUuid,
  parseBrlToCents,
  utf8ByteLength,
} from './money';

describe('money helpers', () => {
  it('formats zero, small, and grouped integer cents in pt-BR BRL without floats', () => {
    expect(formatBrlCents(0)).toBe('R$ 0,00');
    expect(formatBrlCents(5)).toBe('R$ 0,05');
    expect(formatBrlCents(5000)).toBe('R$ 50,00');
    expect(formatBrlCents(100000)).toBe('R$ 1.000,00');
    expect(formatBrlCents(123456789)).toBe('R$ 1.234.567,89');
  });

  it('formats negative amounts with typographic minus sign', () => {
    expect(formatBrlCents(-5000)).toBe('− R$ 50,00');
    expect(formatSignedBrl(-5000)).toBe('− R$ 50,00');
    expect(formatSignedBrl(100000)).toBe('+ R$ 1.000,00');
    expect(formatSignedBrl(0)).toBe('R$ 0,00');
  });

  it('always includes the fictitious label on balance displays', () => {
    expect(formatFictitiousBrl(100000)).toBe('R$ 1.000,00 fictícios');
    expect(formatFictitiousBrl(0)).toBe('R$ 0,00 fictícios');
  });

  it('counts UTF-8 bytes accurately for multibyte passwords', () => {
    expect(utf8ByteLength('abc')).toBe(3);
    expect(utf8ByteLength('é')).toBe(2);
    expect(utf8ByteLength('a'.repeat(72))).toBe(72);
    expect(utf8ByteLength('é'.repeat(37))).toBe(74);
  });

  it('parses valid positive pt-BR BRL strings into exact integer cents', () => {
    expect(parseBrlToCents('50')).toBe(5000);
    expect(parseBrlToCents('50,00')).toBe(5000);
    expect(parseBrlToCents('50,5')).toBe(5050);
    expect(parseBrlToCents('0,01')).toBe(1);
    expect(parseBrlToCents('1.250,50')).toBe(125050);
    expect(parseBrlToCents('R$ 250,00')).toBe(25000);
    expect(parseBrlToCents('  r$ 12,34  ')).toBe(1234);
    expect(parseBrlToCents('1250,99')).toBe(125099);
    expect(parseBrlToCents('90071992547409,91')).toBe(Number.MAX_SAFE_INTEGER);
  });

  it('rejects empty, zero, negative, malformed, dot-decimal, and overflowing inputs', () => {
    expect(parseBrlToCents('')).toBeNull();
    expect(parseBrlToCents('   ')).toBeNull();
    expect(parseBrlToCents('0')).toBeNull();
    expect(parseBrlToCents('0,00')).toBeNull();
    expect(parseBrlToCents('-50')).toBeNull();
    expect(parseBrlToCents('50,123')).toBeNull();
    expect(parseBrlToCents('1.23')).toBeNull();
    expect(parseBrlToCents('50.50')).toBeNull();
    expect(parseBrlToCents('0.500')).toBeNull();
    expect(parseBrlToCents('0.001')).toBeNull();
    expect(parseBrlToCents('00.500')).toBeNull();
    expect(parseBrlToCents('abc')).toBeNull();
    expect(parseBrlToCents('90071992547409,92')).toBeNull();
  });

  it('formats ISO timestamps in pt-BR without comma separator', () => {
    const formatted = formatDateTimePtBr('2026-06-15T14:30:00Z');
    expect(formatted).toMatch(/^\d{2}\/\d{2}\/\d{4} \d{2}:\d{2}$/);
    expect(formatted).not.toContain(',');
  });

  it('validates UUID strings case-insensitively', () => {
    expect(isUuid('550e8400-e29b-41d4-a716-446655440000')).toBe(true);
    expect(isUuid(' 550E8400-E29B-41D4-A716-446655440000 ')).toBe(true);
    expect(isUuid('not-a-uuid')).toBe(false);
    expect(isUuid('550e8400e29b41d4a716446655440000')).toBe(false);
  });
});
