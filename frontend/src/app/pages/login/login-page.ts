import { Component, DestroyRef, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { Router } from '@angular/router';
import { Feedback } from '../../shared/feedback';
import { utf8ByteLength } from '../../core/money';
import { mapApiError, SessionService } from '../../core/session.service';

function normalizeHandle(value: string) {
  return value.trim().toLowerCase();
}

@Component({
  selector: 'app-login-page',
  imports: [ReactiveFormsModule],
  templateUrl: './login-page.html',
  styleUrl: './login-page.scss',
})
export class LoginPage {
  private readonly destroyRef = inject(DestroyRef);
  protected readonly session = inject(SessionService);
  private readonly router = inject(Router);
  protected readonly creating = signal(false);
  private readonly feedback = inject(Feedback);
  protected readonly visible = signal(false);
  protected readonly error = signal('');
  private readonly fb = inject(FormBuilder).nonNullable;
  protected readonly form = this.fb.group({
    handle: this.fb.control('', (control) => {
      const handle = normalizeHandle(control.value);
      if (!handle) return { required: true };
      if (!/^[a-z0-9_]{3,30}$/.test(handle)) return { pattern: true };
      if (this.creating() && (handle === 'issuer' || handle.startsWith('demo_'))) {
        return { reserved: true };
      }
      return null;
    }),
    displayName: this.fb.control({ value: '', disabled: true }, Validators.maxLength(60)),
    password: this.fb.control('', [
      Validators.required,
      (control) => (Array.from(control.value).length < 12 ? { minlength: true } : null),
      (control) => (utf8ByteLength(control.value) > 72 ? { tooLong: true } : null),
    ]),
  });
  protected readonly fields = this.form.controls;

  protected setMode(creating: boolean) {
    if (this.creating() === creating) return;
    this.creating.set(creating);
    this.error.set('');
    if (creating) this.fields.displayName.enable();
    else this.fields.displayName.disable();
    this.fields.handle.updateValueAndValidity();
    this.visible.set(false);
    this.fields.password.reset();
    this.form.markAsUntouched();
  }

  protected async submit() {
    if (this.session.busy()) return;
    this.error.set('');
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }
    const creating = this.creating();
    const { handle, password, displayName } = this.form.getRawValue();
    const credentials = { handle: normalizeHandle(handle), password };
    try {
      if (creating) {
        await this.session.signUp({ ...credentials, displayName: displayName.trim() || undefined });
      } else {
        await this.session.signIn(credentials);
      }
      if (this.destroyRef.destroyed) return;
      this.feedback.confirm(creating ? 'Conta de estudo criada.' : 'Acesso confirmado.');
      await this.router.navigate(['/inicio']);
    } catch (error) {
      if (this.destroyRef.destroyed) return;
      this.error.set(mapApiError(error));
    }
  }
}
