import { describe, expect, it } from 'vitest';
import { formatBrlCents, formatFictitiousBrl, formatSignedBrl, utf8ByteLength } from './money';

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
});
