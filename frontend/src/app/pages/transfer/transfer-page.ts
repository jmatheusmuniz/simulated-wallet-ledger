import { Component, computed, DestroyRef, inject, OnInit, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { ContactView, CreateTransferPayload, TransferResponse } from '../../core/api.models';
import { formatFictitiousBrl, parseBrlToCents } from '../../core/money';
import { mapApiError, SessionService } from '../../core/session.service';
import { mapTransferError, TransferService } from '../../core/transfer.service';
import { injectExpiredSessionHandler } from '../../shared/expired-session';
import { FocusOnRender } from '../../shared/focus-on-render';
import { ReceiptDetails } from '../../shared/receipt-details';
import { SurfaceSheen } from '../../shared/surface-sheen';

@Component({
  selector: 'app-transfer-page',
  imports: [RouterLink, FocusOnRender, ReceiptDetails, SurfaceSheen],
  templateUrl: './transfer-page.html',
  styleUrl: './transfer-page.scss',
})
export class TransferPage implements OnInit {
  private readonly destroyRef = inject(DestroyRef);
  protected readonly session = inject(SessionService);
  private readonly transfer = inject(TransferService);
  private readonly expired = injectExpiredSessionHandler();
  private request = 0;
  private ownHandle = '';
  private draftFingerprint = '';
  private idempotencyKey = '';
  protected readonly formatFictitiousBrl = formatFictitiousBrl;
  protected readonly step = signal(0);
  protected readonly loading = signal(true);
  protected readonly busy = signal(false);
  protected readonly loadError = signal('');
  protected readonly error = signal('');
  protected readonly contacts = signal<ContactView[]>([]);
  protected readonly balance = signal(0);
  protected readonly handle = signal('');
  protected readonly normalized = computed(() =>
    this.handle().trim().replace(/^@/, '').toLowerCase(),
  );
  protected readonly amount = signal('');
  protected readonly cents = computed(() => parseBrlToCents(this.amount()));
  protected readonly description = signal('');
  protected readonly attempted = signal(false);
  protected readonly recipient = signal<ContactView | null>(null);
  protected readonly draft = signal<CreateTransferPayload | null>(null);
  protected readonly receipt = signal<TransferResponse | null>(null);
  protected readonly replayed = signal(false);
  protected focusTarget: 'none' | 'heading' | 'field' = 'none';
  protected readonly handleError = computed(() => {
    if (!this.attempted()) return '';
    if (!/^[a-z0-9_]{3,30}$/.test(this.normalized()))
      return 'Use de 3 a 30 letras, números ou sublinhados no apelido.';
    return this.normalized() === this.ownHandle
      ? 'Você não pode transferir para a própria conta.'
      : '';
  });
  protected readonly amountError = computed(() => {
    if (!this.attempted()) return '';
    const cents = this.cents();
    if (!cents) return 'Informe um valor maior que zero, como 50,00.';
    return cents > this.balance() ? 'Saldo fictício insuficiente.' : '';
  });

  ngOnInit() {
    void this.load();
  }
  protected async load() {
    const request = ++this.request;
    this.loading.set(true);
    this.loadError.set('');
    try {
      const [profile, contacts] = await Promise.all([
        this.session.refreshProfile(),
        this.transfer.getContacts(),
      ]);
      if (this.destroyRef.destroyed || request !== this.request) return;
      this.balance.set(profile.balanceCents);
      this.ownHandle = profile.handle;
      this.contacts.set(contacts);
    } catch (error) {
      if (this.destroyRef.destroyed || request !== this.request || this.expired(error)) return;
      this.loadError.set(mapApiError(error));
    } finally {
      if (!this.destroyRef.destroyed && request === this.request) this.loading.set(false);
    }
  }

  protected async review(handleField: HTMLInputElement, amountField: HTMLInputElement) {
    if (this.busy() || this.step() !== 0) return;
    this.error.set('');
    this.attempted.set(true);
    const amountCents = this.cents();
    if (this.handleError() || this.amountError() || !amountCents) {
      (this.handleError() ? handleField : amountField).focus();
      return;
    }
    const toHandle = this.normalized();
    const description = this.description().trim();
    this.busy.set(true);
    try {
      const recipient =
        this.contacts().find((c) => c.handle === toHandle) ??
        (await this.transfer.lookupRecipient(toHandle));
      if (this.destroyRef.destroyed) return;
      const fingerprint = `${toHandle}|${amountCents}|${description}`;
      if (fingerprint !== this.draftFingerprint) {
        this.idempotencyKey = this.transfer.generateIdempotencyKey();
        this.draftFingerprint = fingerprint;
      }
      this.recipient.set(recipient);
      this.draft.set({ toHandle, amountCents, description: description || undefined });
      this.step.set(1);
    } catch (error) {
      if (this.destroyRef.destroyed || this.expired(error)) return;
      this.error.set(mapTransferError(error));
    } finally {
      if (!this.destroyRef.destroyed) this.busy.set(false);
    }
  }

  protected edit() {
    if (this.busy()) return;
    this.focusTarget = 'heading';
    this.error.set('');
    this.step.set(0);
  }
  protected async confirm() {
    const draft = this.draft();
    if (this.busy() || !draft || this.step() !== 1) return;
    this.busy.set(true);
    this.error.set('');
    try {
      const { receipt, replayed } = await this.transfer.createTransfer(draft, this.idempotencyKey);
      if (this.destroyRef.destroyed) return;
      this.receipt.set(receipt);
      this.replayed.set(replayed);
      this.step.set(2);
    } catch (error) {
      if (this.destroyRef.destroyed || this.expired(error)) return;
      this.error.set(mapTransferError(error));
    } finally {
      if (!this.destroyRef.destroyed) this.busy.set(false);
    }
  }

  protected reset() {
    const receipt = this.receipt();
    if (!receipt) return;
    this.balance.set(receipt.balanceAfterCents);
    this.handle.set('');
    this.amount.set('');
    this.description.set('');
    this.attempted.set(false);
    this.draft.set(null);
    this.recipient.set(null);
    this.receipt.set(null);
    this.replayed.set(false);
    this.draftFingerprint = '';
    this.idempotencyKey = '';
    this.focusTarget = 'field';
    this.step.set(0);
  }
}
