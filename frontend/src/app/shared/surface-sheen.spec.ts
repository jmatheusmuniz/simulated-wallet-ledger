import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { SurfaceSheen } from './surface-sheen';

@Component({
  template: '<div appSurfaceSheen></div>',
  imports: [SurfaceSheen],
})
class HostComponent {}

async function setup(matches = true) {
  const mediaQuery = vi.fn(() => ({ matches }));
  vi.stubGlobal('matchMedia', mediaQuery);
  TestBed.configureTestingModule({ imports: [HostComponent] });
  const fixture = TestBed.createComponent(HostComponent);
  fixture.detectChanges();
  await fixture.whenStable();

  let frameCallback: FrameRequestCallback | undefined;
  const requestFrame = vi.fn((callback: FrameRequestCallback) => {
    frameCallback = callback;
    return 7;
  });
  const cancelFrame = vi.fn();
  vi.stubGlobal('requestAnimationFrame', requestFrame);
  vi.stubGlobal('cancelAnimationFrame', cancelFrame);

  const host: HTMLElement = fixture.nativeElement.querySelector('div');
  const box =
    typeof DOMRect === 'function'
      ? new DOMRect(10, 20, 200, 100)
      : ({ left: 10, top: 20 } as DOMRect);
  vi.spyOn(host, 'getBoundingClientRect').mockReturnValue(box);

  const send = (type: string, pointerType = 'mouse') => {
    const init = { clientX: 60, clientY: 50 };
    host.dispatchEvent(
      typeof PointerEvent === 'function'
        ? new PointerEvent(type, { ...init, pointerType })
        : Object.defineProperty(new MouseEvent(type, init), 'pointerType', { value: pointerType }),
    );
  };
  const flush = () => frameCallback?.(0);

  return { fixture, host, mediaQuery, requestFrame, cancelFrame, send, flush };
}

afterEach(() => vi.unstubAllGlobals());

describe('SurfaceSheen', () => {
  it('moves the highlight to the mouse position inside the card', async () => {
    const { host, mediaQuery, send, flush } = await setup();
    send('pointermove');
    flush();
    expect(host.classList.contains('surface-sheen')).toBe(true);
    expect(host.style.getPropertyValue('--sheen-x')).toBe('50px');
    expect(host.style.getPropertyValue('--sheen-y')).toBe('30px');
    expect(host.style.getPropertyValue('--sheen-on')).toBe('1');
    expect(mediaQuery).toHaveBeenCalledWith(
      '(hover: hover) and (prefers-reduced-motion: no-preference)',
    );
  });

  it('requests only one animation frame for several moves in the same frame', async () => {
    const { send, requestFrame } = await setup();
    send('pointermove');
    send('pointermove');
    send('pointermove');
    expect(requestFrame).toHaveBeenCalledTimes(1);
  });

  it('resets the highlight on pointerleave', async () => {
    const { host, send, flush } = await setup();
    send('pointermove');
    flush();
    send('pointerleave');
    expect(host.style.getPropertyValue('--sheen-on')).toBe('0');
  });

  it('cancels a pending frame when the pointer leaves before it runs', async () => {
    const { send, cancelFrame } = await setup();
    send('pointermove');
    send('pointerleave');
    expect(cancelFrame).toHaveBeenCalledWith(7);
  });

  it('ignores touch pointers and leaves no style behind', async () => {
    const { host, requestFrame, send } = await setup();
    send('pointermove', 'touch');
    send('pointerleave', 'touch');
    expect(requestFrame).not.toHaveBeenCalled();
    expect(host.getAttribute('style')).toBeNull();
  });

  it('does nothing when the media query does not match', async () => {
    const { host, requestFrame, send } = await setup(false);
    send('pointermove');
    send('pointerleave');
    expect(requestFrame).not.toHaveBeenCalled();
    expect(host.getAttribute('style')).toBeNull();
  });

  it('cancels a pending frame on destroy and stops listening', async () => {
    const { fixture, requestFrame, cancelFrame, send } = await setup();
    send('pointermove');
    fixture.destroy();
    expect(cancelFrame).toHaveBeenCalledWith(7);
    send('pointermove');
    expect(requestFrame).toHaveBeenCalledTimes(1);
  });
});
