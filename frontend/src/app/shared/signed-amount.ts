import { Component, input } from '@angular/core';
import { formatSignedBrl } from '../core/money';

@Component({
  selector: 'app-signed-amount',
  template: `
    @let credit = cents() > 0;
    <span class="amount tabular-nums" [class.credit]="credit" [class.debit]="!credit">
      <span class="direction">
        <svg viewBox="0 0 24 24" aria-hidden="true">
          <path [attr.d]="credit ? 'M6 18 18 6M6 7v11h11' : 'M6 18 18 6M7 6h11v11'" />
        </svg>
        {{ credit ? 'Crédito' : 'Débito' }}
      </span>
      <strong>{{ formatSignedBrl(cents()) }} fictícios</strong>
    </span>
  `,
  styleUrl: './signed-amount.scss',
})
export class SignedAmount {
  readonly cents = input.required<number>();
  protected readonly formatSignedBrl = formatSignedBrl;
}
