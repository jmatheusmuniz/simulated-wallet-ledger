import { provideHttpClient } from '@angular/common/http';
import { TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { describe, expect, it, vi } from 'vitest';
import { SessionService } from './core/session.service';
import { App } from './app';

describe('App', () => {
  function setup() {
    TestBed.configureTestingModule({ providers: [provideRouter([]), provideHttpClient()] });
    const session = TestBed.inject(SessionService);
    vi.spyOn(session, 'ensureLoaded').mockResolvedValue(null);
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    const fixture = TestBed.createComponent(App);
    const root: HTMLElement = fixture.nativeElement;
    const links = () => Array.from(root.querySelectorAll('nav a'), (a) => a.textContent.trim());
    return { fixture, session, navigate, root, links };
  }

  it('mantém o aviso e os links públicos mesmo quando a sessão não carrega', async () => {
    const { fixture, session, root, links } = setup();
    vi.mocked(session.ensureLoaded).mockRejectedValue(new Error());
    fixture.detectChanges();
    await fixture.whenStable();
    expect(session.ensureLoaded).toHaveBeenCalledOnce();
    expect(root.querySelector('footer app-simulation-notice')?.textContent).toContain(
      'Simulação para estudo.',
    );
    expect(root.querySelector('a[href="#main-content"]')).toBeTruthy();
    expect(links()).toEqual(['Auditoria', 'Entrar']);
  });

  it('permite repetir a saída quando o servidor não confirma', async () => {
    const { fixture, session, root, navigate } = setup();
    session.user.set({ handle: 'ceu', displayName: 'Céu', balanceCents: 0, demo: false });
    const signOut = vi
      .spyOn(session, 'signOut')
      .mockImplementationOnce(async () => {
        session.user.set(null);
        throw new Error();
      })
      .mockResolvedValue();
    fixture.detectChanges();
    root.querySelector<HTMLButtonElement>('header button')!.click();
    await fixture.whenStable();
    expect(navigate).toHaveBeenCalledWith(['/']);
    root.querySelector<HTMLButtonElement>('[role=alert] button')!.click();
    await fixture.whenStable();
    expect(signOut).toHaveBeenCalledTimes(2);
    expect(root.querySelector('[role=alert]')).toBeNull();
  });

  it('sinaliza o carregamento sem anunciar sucesso antecipado', async () => {
    const { session, root, fixture } = setup();
    session.busy.set(true);
    fixture.detectChanges();
    expect(root.querySelector('[role=progressbar]')).toBeTruthy();
    session.busy.set(false);
    fixture.detectChanges();
    expect(root.querySelector('[role=progressbar]')).toBeNull();
    expect(root.querySelector('.confirmation')).toBeNull();
  });

  it('mostra links da carteira e encerra a sessão', async () => {
    const { fixture, session, root, links, navigate } = setup();
    session.user.set({ handle: 'ceu', displayName: 'Céu', balanceCents: 0, demo: false });
    const signOut = vi.spyOn(session, 'signOut').mockResolvedValue();
    fixture.detectChanges();
    expect(links()).toEqual(['Início', 'Transferir', 'Extrato', 'Auditoria']);
    root.querySelector<HTMLButtonElement>('header button')!.click();
    await fixture.whenStable();
    expect(signOut).toHaveBeenCalledOnce();
    expect(root.querySelector('.confirmation')?.textContent).toContain('Sessão encerrada');
    expect(navigate).toHaveBeenCalledWith(['/']);
  });

  it('clears stale signOutFailed after signing back in so later expiry hides the banner', async () => {
    const { fixture, session, root } = setup();
    const user = { handle: 'ceu', displayName: 'Céu', balanceCents: 0, demo: false };
    session.user.set(user);
    vi.spyOn(session, 'signOut').mockImplementationOnce(async () => {
      session.user.set(null);
      throw new Error();
    });
    fixture.detectChanges();
    root.querySelector<HTMLButtonElement>('header button')!.click();
    await fixture.whenStable();
    fixture.detectChanges();
    expect(root.querySelector('[role=alert]')).toBeTruthy();

    session.user.set(user);
    fixture.detectChanges();
    expect(root.querySelector('[role=alert]')).toBeNull();

    session.user.set(null);
    fixture.detectChanges();
    expect(root.querySelector('[role=alert]')).toBeNull();
  });
});
