import { Component, inject } from '@angular/core';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { Landscape } from '../../shared/landscape/landscape';
import { SessionService } from '../../core/session.service';

@Component({
  selector: 'app-placeholder-page',
  imports: [RouterLink, Landscape],
  templateUrl: './placeholder-page.html',
  styleUrl: './placeholder-page.scss',
})
export class PlaceholderPage {
  protected readonly data = inject(ActivatedRoute).snapshot.data;
  protected readonly session = inject(SessionService);
}
