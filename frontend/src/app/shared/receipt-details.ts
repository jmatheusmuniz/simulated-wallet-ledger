import { Component, DestroyRef, inject, input, signal } from '@angular/core';
import { TransferResponse } from '../core/api.models';
import { formatDateTimePtBr, formatFictitiousBrl } from '../core/money';
import { Feedback } from './feedback';
import { SignedAmount } from './signed-amount';

@Component({
  selector: 'app-receipt-details',
  imports: [SignedAmount],
  templateUrl: './receipt-details.html',
  styleUrl: './receipt-details.scss',
})
export class ReceiptDetails {
  readonly receipt = input.required<TransferResponse>();
  readonly sender = input<string | null>(null);
  readonly recipient = input<string | null>(null);
  readonly credit = input(false);
  protected readonly formatDateTimePtBr = formatDateTimePtBr;
  protected readonly formatFictitiousBrl = formatFictitiousBrl;
  protected readonly copyFailed = signal(false);
  private readonly feedback = inject(Feedback);
  private readonly destroyRef = inject(DestroyRef);

  protected async copy(number: HTMLElement) {
    this.copyFailed.set(false);
    try {
      if (!navigator.clipboard?.writeText) throw new Error('Clipboard unavailable');
      await navigator.clipboard.writeText(this.receipt().transactionId);
      if (this.destroyRef.destroyed) return;
      this.feedback.confirm('Número copiado.');
    } catch {
      if (this.destroyRef.destroyed) return;
      const range = document.createRange();
      range.selectNodeContents(number);
      const selection = window.getSelection();
      selection?.removeAllRanges();
      selection?.addRange(range);
      this.copyFailed.set(true);
    }
  }
}
