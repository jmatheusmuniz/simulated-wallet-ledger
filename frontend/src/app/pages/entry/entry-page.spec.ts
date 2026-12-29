import { provideHttpClient, HttpErrorResponse } from '@angular/common/http';
import { TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { describe, expect, it, vi } from 'vitest';
import { SessionService } from '../../core/session.service';
import { EntryPage } from './entry-page';

describe('EntryPage', () => {
  function setup() {
    TestBed.configureTestingModule({ providers: [provideRouter([]), provideHttpClient()] });
    const session = TestBed.inject(SessionService);
    const demo = vi.spyOn(session, 'startDemoSession').mockResolvedValue({
      handle: 'demo_1',
      displayName: 'Lua',
      demo: true,
      balanceCents: 100000,
    });
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    const fixture = TestBed.createComponent(EntryPage);
    fixture.detectChanges();
    const root: HTMLElement = fixture.nativeElement;
    return { fixture, root, demo, navigate, session };
  }

  it('mostra o aviso e abre a demonstração', async () => {
    const { root, demo, navigate, fixture } = setup();
    expect(root.querySelector('.banner')?.textContent).toContain('Simulação para estudo.');
    const button = root.querySelector('button')!;
    expect(button.textContent).toContain('Testar agora');
    button.click();
    await fixture.whenStable();
    expect(demo).toHaveBeenCalledOnce();
    expect(navigate).toHaveBeenCalledWith(['/inicio']);
  });

  it('atualiza os dois lançamentos sem alterar o saldo da sessão', () => {
    const { root, fixture, demo } = setup();
    const more = root.querySelector<HTMLButtonElement>('[aria-label="Aumentar valor do exemplo"]')!;
    expect(root.querySelector('.debit')?.textContent).toContain('− R$ 50,00');
    more.click();
    fixture.detectChanges();
    expect(root.querySelector('.debit')?.textContent).toContain('− R$ 60,00');
    expect(root.querySelector('.credit')?.textContent).toContain('+ R$ 60,00');
    expect(root.querySelector('.total')?.textContent).toContain('R$ 0,00');
    expect(demo).not.toHaveBeenCalled();
  });

  it('permite repetir após falha', async () => {
    const { root, demo, navigate, fixture } = setup();
    demo.mockRejectedValueOnce(new HttpErrorResponse({ status: 0 }));
    root.querySelector('button')!.click();
    await fixture.whenStable();
    expect(root.querySelector('[role=alert]')?.textContent).toContain('Sem conexão');
    expect(navigate).not.toHaveBeenCalled();
    root.querySelector<HTMLButtonElement>('[role=alert] button')!.click();
    await fixture.whenStable();
    expect(demo).toHaveBeenCalledTimes(2);
  });

  it('oferece a carteira ativa sem substituir a sessão', () => {
    const { root, session, fixture } = setup();
    session.user.set({ handle: 'lua', displayName: 'Lua', demo: false, balanceCents: 0 });
    fixture.detectChanges();
    expect(root.querySelector('a[href="/inicio"]')?.textContent).toContain('@lua');
  });

  it('does not navigate if destroyed before startDemoSession finishes', async () => {
    const { root, demo, navigate, fixture } = setup();
    let resolveDemo!: (value: {
      handle: string;
      displayName: string;
      demo: boolean;
      balanceCents: number;
    }) => void;
    demo.mockReturnValue(new Promise((resolve) => (resolveDemo = resolve)));

    root.querySelector('button')!.click();
    fixture.destroy();
    resolveDemo({ handle: 'demo_1', displayName: 'Lua', demo: true, balanceCents: 100000 });
    await Promise.resolve();
    await Promise.resolve();

    expect(navigate).not.toHaveBeenCalled();
  });

  it('ignores startDemo clicks while session is busy', async () => {
    const { root, session, demo, fixture } = setup();
    session.busy.set(true);
    fixture.detectChanges();

    (fixture.componentInstance as unknown as { startDemo: () => Promise<void> }).startDemo();
    await fixture.whenStable();

    expect(demo).not.toHaveBeenCalled();
  });
});
