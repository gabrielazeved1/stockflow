import { HttpErrorResponse } from '@angular/common/http';
import { AbstractControl } from '@angular/forms';

export interface FieldError {
  field: string;
  message: string;
}

export interface Problem {
  type: string;
  title: string;
  status: number;
  detail: string;
  errors: FieldError[];
}

export const NETWORK_PROBLEM_TYPE = 'network';

export function toProblem(response: HttpErrorResponse): Problem {
  if (response.status === 0) {
    return {
      type: NETWORK_PROBLEM_TYPE,
      title: 'Sem conexão',
      status: 0,
      detail: 'Não foi possível falar com o servidor. Verifique a conexão e tente de novo.',
      errors: [],
    };
  }
  const body: unknown = response.error;
  if (isProblemBody(body)) {
    return {
      type: body.type,
      title: body.title ?? '',
      status: body.status ?? response.status,
      detail: body.detail ?? '',
      errors: Array.isArray(body.errors) ? body.errors : [],
    };
  }
  return {
    type: 'about:blank',
    title: 'Erro no servidor',
    status: response.status,
    detail: `O servidor respondeu com erro (${response.status}). Tente de novo em instantes.`,
    errors: [],
  };
}

// as telas recebem erros de várias fontes: do HttpClient direto ou embrulhados em cause, como faz o resource
export function problemOf(error: unknown): Problem {
  if (error instanceof HttpErrorResponse) {
    return toProblem(error);
  }
  if (error instanceof Error && error.cause instanceof HttpErrorResponse) {
    return toProblem(error.cause);
  }
  return {
    type: 'about:blank',
    title: 'Erro inesperado',
    status: 0,
    detail: 'Algo deu errado nesta tela. Recarregue a página e tente de novo.',
    errors: [],
  };
}

// devolve as mensagens sem controle correspondente para a tela mostrá-las no topo do formulário
export function applyServerErrors(form: AbstractControl, problem: Problem): string[] {
  const unmatched: string[] = [];
  for (const { field, message } of problem.errors) {
    const control = form.get(field);
    if (control) {
      control.setErrors({ server: message });
      control.markAsTouched();
    } else {
      unmatched.push(message);
    }
  }
  return unmatched;
}

export function isConcurrentModification(problem: Problem): boolean {
  return problem.type === '/problems/concurrent-modification';
}

interface ProblemBody {
  type: string;
  title?: string;
  status?: number;
  detail?: string;
  errors?: FieldError[];
}

function isProblemBody(body: unknown): body is ProblemBody {
  return typeof body === 'object' && body !== null && typeof (body as ProblemBody).type === 'string';
}
