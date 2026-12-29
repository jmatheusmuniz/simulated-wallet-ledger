import { Component, input } from '@angular/core';
import { RouterLink } from '@angular/router';
import { StatementEntry } from '../core/api.models';
import { formatDateTimePtBr, formatFictitiousBrl } from '../core/money';
import { FocusOnRender } from './focus-on-render';
import { SignedAmount } from './signed-amount';

@Component({
  selector: 'app-entry-list',
  imports: [RouterLink, SignedAmount, FocusOnRender],
  templateUrl: './entry-list.html',
  styleUrl: './entry-list.scss',
})
export class EntryList {
  readonly focusIndex = input(-1);
  readonly entries = input.required<StatementEntry[]>();
  protected readonly formatDateTimePtBr = formatDateTimePtBr;
  protected readonly formatFictitiousBrl = formatFictitiousBrl;
}
