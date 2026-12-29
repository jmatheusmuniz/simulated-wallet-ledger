import {
  afterNextRender,
  booleanAttribute,
  Directive,
  ElementRef,
  inject,
  input,
} from '@angular/core';

@Directive({ selector: '[appFocusOnRender]' })
export class FocusOnRender {
  readonly appFocusOnRender = input(true, { transform: booleanAttribute });
  constructor() {
    const element = inject(ElementRef<HTMLElement>);
    afterNextRender(() => {
      if (this.appFocusOnRender()) element.nativeElement.focus();
    });
  }
}
