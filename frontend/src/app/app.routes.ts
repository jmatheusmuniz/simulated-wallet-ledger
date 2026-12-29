import { Routes } from '@angular/router';
import { authGuard } from './core/auth.guard';
import { EntryPage } from './pages/entry/entry-page';
import { HomePage } from './pages/home/home-page';
import { LoginPage } from './pages/login/login-page';
import { PlaceholderPage } from './pages/placeholder/placeholder-page';

export const routes: Routes = [
  { path: '', component: EntryPage },
  { path: 'entrar', component: LoginPage },
  { path: 'inicio', component: HomePage, canActivate: [authGuard] },
  {
    path: 'transferir',
    component: PlaceholderPage,
    canActivate: [authGuard],
    data: {
      title: 'Transferir',
      description:
        'O formulário de transferência em três passos (dados, revisão e comprovante) chega na Etapa 8.',
    },
  },
  {
    path: 'extrato',
    component: PlaceholderPage,
    canActivate: [authGuard],
    data: {
      title: 'Extrato completo',
      description: 'A consulta paginada de lançamentos com cursor chega na Etapa 8.',
    },
  },
  {
    path: 'auditoria',
    component: PlaceholderPage,
    data: {
      title: 'Auditoria pública',
      description:
        'O painel público de conferência com os totais da última reconciliação chega na Etapa 8.',
    },
  },
  { path: '**', redirectTo: '' },
];
