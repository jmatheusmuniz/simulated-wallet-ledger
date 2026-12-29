import { HttpErrorResponse } from '@angular/common/http';
import { inject } from '@angular/core';
import { Router } from '@angular/router';
import { SessionService } from '../core/session.service';

export function injectExpiredSessionHandler() {
  const session = inject(SessionService);
  const router = inject(Router);
  return (error: unknown) => {
    if (!(error instanceof HttpErrorResponse) || error.status !== 401) return false;
    session.user.set(null);
    void router.navigate(['/']);
    return true;
  };
}
