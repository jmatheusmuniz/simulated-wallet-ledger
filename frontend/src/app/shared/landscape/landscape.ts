import { Component, DestroyRef, ElementRef, inject, afterNextRender } from '@angular/core';

@Component({
  selector: 'app-landscape',
  templateUrl: './landscape.html',
  styleUrl: './landscape.scss',
  host: { 'aria-hidden': 'true' },
})
export class Landscape {
  constructor() {
    const host: HTMLElement = inject(ElementRef).nativeElement;
    const destroy = inject(DestroyRef);
    afterNextRender(() => {
      if (typeof matchMedia !== 'function') return;
      const motion = matchMedia('(hover: hover) and (prefers-reduced-motion: no-preference)');
      const events = new AbortController();
      let frame = 0;
      let x = 0;
      let y = 0;
      const paint = () => {
        frame = 0;
        host.style.setProperty('--x', x + 'px');
        host.style.setProperty('--y', y + 'px');
      };
      host.addEventListener(
        'pointermove',
        (event) => {
          if (!motion.matches || event.pointerType !== 'mouse') return;
          x = (event.offsetX / host.clientWidth - 0.5) * 14;
          y = (event.offsetY / host.clientHeight - 0.5) * 8;
          if (!frame) frame = requestAnimationFrame(paint);
        },
        { signal: events.signal },
      );
      host.addEventListener(
        'pointerleave',
        () => {
          x = y = 0;
          if (!frame) frame = requestAnimationFrame(paint);
        },
        { signal: events.signal },
      );
      destroy.onDestroy(() => {
        events.abort();
        cancelAnimationFrame(frame);
      });
    });
  }
}
