import { afterNextRender, DestroyRef, Directive, ElementRef, inject } from '@angular/core';

/** Moves a soft highlight across a card with the mouse. Values go through CSSOM, which the strict CSP allows. */
@Directive({ selector: '[appSurfaceSheen]', host: { class: 'surface-sheen' } })
export class SurfaceSheen {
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
        const box = host.getBoundingClientRect();
        host.style.setProperty('--sheen-x', x - box.left + 'px');
        host.style.setProperty('--sheen-y', y - box.top + 'px');
        host.style.setProperty('--sheen-on', '1');
      };
      host.addEventListener(
        'pointermove',
        (event) => {
          if (!motion.matches || event.pointerType !== 'mouse') return;
          x = event.clientX;
          y = event.clientY;
          if (!frame) frame = requestAnimationFrame(paint);
        },
        { signal: events.signal },
      );
      host.addEventListener(
        'pointerleave',
        () => {
          cancelAnimationFrame(frame);
          frame = 0;
          if (host.style.getPropertyValue('--sheen-on')) host.style.setProperty('--sheen-on', '0');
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
