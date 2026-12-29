import { Routes } from '@angular/router';
import { authGuard } from './core/auth.guard';
import { AuditPage } from './pages/audit/audit-page';
import { EntryPage } from './pages/entry/entry-page';
import { HomePage } from './pages/home/home-page';
import { LoginPage } from './pages/login/login-page';
import { ReceiptPage } from './pages/receipt/receipt-page';
import { StatementPage } from './pages/statement/statement-page';
import { TransferPage } from './pages/transfer/transfer-page';

export const routes: Routes = [
  { path: '', component: EntryPage },
  { path: 'entrar', component: LoginPage },
  { path: 'inicio', component: HomePage, canActivate: [authGuard] },
  { path: 'transferir', component: TransferPage, canActivate: [authGuard] },
  { path: 'comprovante/:id', component: ReceiptPage, canActivate: [authGuard] },
  { path: 'extrato', component: StatementPage, canActivate: [authGuard] },
  { path: 'auditoria', component: AuditPage },
  { path: '**', redirectTo: '' },
];
