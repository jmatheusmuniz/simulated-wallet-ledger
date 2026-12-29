import { Component, input } from '@angular/core';

@Component({
  selector: 'app-simulation-notice',
  templateUrl: './simulation-notice.html',
  styleUrl: './simulation-notice.scss',
})
export class SimulationNotice {
  readonly variant = input<'banner' | 'footer'>('footer');
}
