import { inject } from '@angular/core';
import { CanActivateFn, Router } from '@angular/router';
import { Session } from '../core/auth/session';

// rn14: o operador não registra ajuste, nem digitando o endereço
export const adjustmentGuard: CanActivateFn = (route) =>
  route.queryParamMap.get('tipo') === 'ajuste' && !inject(Session).canManage()
    ? inject(Router).createUrlTree(['/acesso-negado'])
    : true;
