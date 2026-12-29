import { HttpErrorResponse, provideHttpClient } from '@angular/common/http';
import { TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { describe, expect, it, vi } from 'vitest';
import { SessionService } from '../../core/session.service';
import { LoginPage } from './login-page';

describe('LoginPage', () => {
  const password = 'exemplo-1234';
  function setup() {
    TestBed.configureTestingModule({ providers: [provideRouter([]), provideHttpClient()] });
    const session = TestBed.inject(SessionService);
    const profile = { handle: 'lua', displayName: 'Lua', balanceCents: 0, demo: false };
    const signIn = vi.spyOn(session, 'signIn').mockResolvedValue(profile);
    const signUp = vi.spyOn(session, 'signUp').mockResolvedValue(profile);
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    const fixture = TestBed.createComponent(LoginPage);
    const root: HTMLElement = fixture.nativeElement;
    fixture.detectChanges();
    const toggle = (index: number) => {
      root.querySelectorAll<HTMLButtonElement>('[aria-pressed]')[index].click();
      fixture.detectChanges();
    };
    const fill = (id: string, value: string) => {
      const input = root.querySelector<HTMLInputElement>('#' + id)!;
      input.value = value;
      input.dispatchEvent(new Event('input'));
      fixture.detectChanges();
    };
    const submit = async () => {
      root.querySelector<HTMLButtonElement>('button[type=submit]')!.click();
      await fixture.whenStable();
    };
    return { root, toggle, fill, submit, navigate, signIn, signUp, fixture };
  }

  it('alterna modos sem validar o campo oculto', async () => {
    const { root, toggle, fill, submit, signIn, navigate } = setup();
    toggle(1);
    expect(root.querySelector('[aria-pressed=true]')?.textContent.trim()).toBe('Criar conta');
    fill('displayName', 'a'.repeat(61));
    toggle(0);
    expect(root.querySelector('#displayName')).toBeNull();
    fill('handle', ' Lua ');
    fill('password', password);
    await submit();
    expect(signIn).toHaveBeenCalledWith({ handle: 'lua', password });
    expect(navigate).toHaveBeenCalledWith(['/inicio']);
  });

  it('permite conferir a senha e a oculta ao trocar de modo', () => {
    const { root, toggle, fill, fixture } = setup();
    fill('password', password);
    const input = root.querySelector<HTMLInputElement>('#password')!;
    expect(input.type).toBe('password');
    root.querySelector<HTMLButtonElement>('[aria-label="Mostrar senha"]')!.click();
    fixture.detectChanges();
    expect(input.type).toBe('text');
    expect(input.value).toBe(password);
    toggle(1);
    expect(input.type).toBe('password');
    expect(input.value).toBe('');
  });

  it('cria a conta com o nome opcional', async () => {
    const { toggle, fill, submit, signUp, navigate } = setup();
    toggle(1);
    fill('handle', ' LuA_2 ');
    fill('displayName', ' Lua ');
    fill('password', password);
    await submit();
    expect(signUp).toHaveBeenCalledWith({ handle: 'lua_2', displayName: 'Lua', password });
    expect(navigate).toHaveBeenCalledWith(['/inicio']);
  });

  it.each(['demo_teste', ' ISSUER ', 'a!a', 'ab', 'a'.repeat(31), '  '])(
    'recusa o apelido %s no cadastro',
    async (handle) => {
      const { root, toggle, fill, submit, signUp } = setup();
      toggle(1);
      fill('handle', handle);
      fill('password', password);
      await submit();
      expect(signUp).not.toHaveBeenCalled();
      expect(root.querySelector('#handle')?.getAttribute('aria-invalid')).toBe('true');
    },
  );

  it.each(['curta', 'á'.repeat(37), ''])('recusa senha inválida (%s)', async (value) => {
    const { root, fill, submit, signIn } = setup();
    fill('handle', 'lua');
    fill('password', value);
    if (value.length > 12) expect(root.textContent).toContain('72 bytes');
    await submit();
    expect(signIn).not.toHaveBeenCalled();
    expect(root.querySelector('#password')?.getAttribute('aria-invalid')).toBe('true');
  });

  it('mantém a mensagem em português se a API devolver detalhes em inglês', async () => {
    const { root, fill, submit, signIn } = setup();
    signIn.mockRejectedValue(
      new HttpErrorResponse({ status: 400, error: { detail: 'Invalid request' } }),
    );
    fill('handle', 'lua');
    fill('password', password);
    await submit();
    expect(root.querySelector('[role=alert]')?.textContent).toContain('Dados inválidos');
  });

  it('aceita exatamente 72 bytes e traduz erro da API', async () => {
    const { root, fill, submit, signIn, navigate } = setup();
    signIn.mockRejectedValue(new HttpErrorResponse({ status: 401 }));
    fill('handle', 'lua');
    fill('password', 'á'.repeat(36));
    await submit();
    expect(signIn).toHaveBeenCalledOnce();
    expect(root.querySelector('[role=alert]')?.textContent).toContain(
      'Apelido ou senha incorretos.',
    );
    expect(navigate).not.toHaveBeenCalled();
  });

  it('does not navigate if destroyed before signIn finishes', async () => {
    const { fill, signIn, navigate, root, fixture } = setup();
    let resolveSignIn!: (value: {
      handle: string;
      displayName: string;
      balanceCents: number;
      demo: boolean;
    }) => void;
    signIn.mockReturnValue(new Promise((resolve) => (resolveSignIn = resolve)));

    fill('handle', 'lua');
    fill('password', password);
    root.querySelector<HTMLButtonElement>('button[type=submit]')!.click();
    fixture.destroy();
    resolveSignIn({ handle: 'lua', displayName: 'Lua', balanceCents: 0, demo: false });
    await Promise.resolve();
    await Promise.resolve();

    expect(navigate).not.toHaveBeenCalled();
  });
});
