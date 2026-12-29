import { HttpErrorResponse } from '@angular/common/http';
import { Component, DestroyRef, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { TransferReceiptView } from '../../core/api.models';
import { isUuid } from '../../core/money';
import { mapApiError, SessionService } from '../../core/session.service';
import { TransferService } from '../../core/transfer.service';
import { injectExpiredSessionHandler } from '../../shared/expired-session';
import { FocusOnRender } from '../../shared/focus-on-render';
import { ReceiptDetails } from '../../shared/receipt-details';

@Component({
  selector: 'app-receipt-page',
  imports: [RouterLink, ReceiptDetails, FocusOnRender],
  templateUrl: './receipt-page.html',
  styleUrl: './receipt-page.scss',
})
export class ReceiptPage {
  private readonly destroyRef = inject(DestroyRef);
  protected readonly session = inject(SessionService);
  private readonly transfer = inject(TransferService);
  private readonly expired = injectExpiredSessionHandler();
  protected readonly receipt = signal<TransferReceiptView | null>(null);
  protected readonly error = signal('');
  protected readonly notFound = signal(false);
  protected readonly loading = signal(true);
  private request = 0;
  private id = '';
  constructor() {
    inject(ActivatedRoute)
      .paramMap.pipe(takeUntilDestroyed())
      .subscribe((params) => {
        this.id = params.get('id') ?? '';
        void this.load();
      });
  }
  protected async load() {
    const request = ++this.request;
    this.receipt.set(null);
    this.error.set('');
    this.notFound.set(!isUuid(this.id));
    this.loading.set(!this.notFound());
    if (this.notFound()) return;
    try {
      const receipt = await this.transfer.getReceipt(this.id.trim());
      if (this.destroyRef.destroyed || request !== this.request) return;
      this.receipt.set(receipt);
    } catch (error) {
      if (this.destroyRef.destroyed || request !== this.request || this.expired(error)) return;
      if (error instanceof HttpErrorResponse && [400, 404].includes(error.status))
        this.notFound.set(true);
      else this.error.set(mapApiError(error));
    } finally {
      if (!this.destroyRef.destroyed && request === this.request) this.loading.set(false);
    }
  }
}
