import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { SimulationNotice } from './simulation-notice';

describe('SimulationNotice', () => {
  it.each(['footer', 'banner'])('exibe o aviso completo em %s', (variant) => {
    const fixture = TestBed.createComponent(SimulationNotice);
    if (variant === 'banner') fixture.componentRef.setInput('variant', variant);
    fixture.detectChanges();
    const root: HTMLElement = fixture.nativeElement;
    expect(root.querySelector('.' + variant)?.textContent.trim()).toBe(
      'Simulação para estudo. Este projeto não é banco nem instituição de pagamento, não movimenta dinheiro real e não tem ligação com nenhuma empresa. Não informe dados pessoais.',
    );
    expect(root.querySelector('svg[aria-hidden="true"]')).toBeTruthy();
  });
});
