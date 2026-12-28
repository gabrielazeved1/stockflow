import { HttpErrorResponse, HttpHeaders } from '@angular/common/http';
import { FormControl, FormGroup } from '@angular/forms';
import { applyServerErrors, isConcurrentModification, Problem, problemOf, toProblem } from './problem';

function problemResponse(status: number, body: object): HttpErrorResponse {
  return new HttpErrorResponse({
    status,
    error: body,
    headers: new HttpHeaders({ 'Content-Type': 'application/problem+json' }),
  });
}

describe('problem', () => {
  describe('toProblem', () => {
    it('should read the problem details sent by the api', () => {
      const problem = toProblem(
        problemResponse(400, {
          type: '/problems/validation-error',
          title: 'Dados inválidos',
          status: 400,
          detail: 'Um ou mais campos são inválidos',
          errors: [{ field: 'sku', message: 'é obrigatório' }],
        }),
      );

      expect(problem).toEqual<Problem>({
        type: '/problems/validation-error',
        title: 'Dados inválidos',
        status: 400,
        detail: 'Um ou mais campos são inválidos',
        errors: [{ field: 'sku', message: 'é obrigatório' }],
      });
    });

    it('should turn a missing connection into a network problem', () => {
      const problem = toProblem(new HttpErrorResponse({ status: 0, error: new ProgressEvent('error') }));

      expect(problem.type).toBe('network');
      expect(problem.status).toBe(0);
      expect(problem.detail).toBe(
        'Não foi possível falar com o servidor. Verifique a conexão e tente de novo.',
      );
      expect(problem.errors).toEqual([]);
    });

    it('should give a generic problem when a gateway answers without json', () => {
      const problem = toProblem(
        new HttpErrorResponse({ status: 502, statusText: 'Bad Gateway', error: '<html>erro</html>' }),
      );

      expect(problem.type).toBe('about:blank');
      expect(problem.status).toBe(502);
      expect(problem.detail).toBe('O servidor respondeu com erro (502). Tente de novo em instantes.');
      expect(problem.errors).toEqual([]);
    });
  });

  describe('applyServerErrors', () => {
    it('should put each message on the control with the same name, nested ones included', () => {
      const form = new FormGroup({
        legalName: new FormControl(''),
        address: new FormGroup({ zipCode: new FormControl('') }),
      });

      const unmatched = applyServerErrors(form, {
        type: '/problems/validation-error',
        title: 'Dados inválidos',
        status: 400,
        detail: '',
        errors: [
          { field: 'legalName', message: 'é obrigatório' },
          { field: 'address.zipCode', message: 'deve ter 8 dígitos' },
          { field: 'createdAt', message: 'campo desconhecido' },
        ],
      });

      expect(form.get('legalName')?.errors).toEqual({ server: 'é obrigatório' });
      expect(form.get('address.zipCode')?.errors).toEqual({ server: 'deve ter 8 dígitos' });
      expect(unmatched).toEqual(['campo desconhecido']);
    });
  });

  describe('problemOf', () => {
    it('should read an http error directly or wrapped as the cause of another error', () => {
      const http = new HttpErrorResponse({ status: 0 });

      expect(problemOf(http).type).toBe('network');
      expect(problemOf(new Error('envolvido', { cause: http })).type).toBe('network');
    });

    it('should give a generic problem for an error that did not come from the api', () => {
      const problem = problemOf(new TypeError('x is undefined'));

      expect(problem.type).toBe('about:blank');
      expect(problem.detail).toBe('Algo deu errado nesta tela. Recarregue a página e tente de novo.');
    });
  });

  it('should recognize only the concurrent modification problem', () => {
    const base: Problem = { type: '', title: '', status: 409, detail: '', errors: [] };

    expect(isConcurrentModification({ ...base, type: '/problems/concurrent-modification' })).toBe(true);
    expect(isConcurrentModification({ ...base, type: '/problems/duplicate-resource' })).toBe(false);
  });
});
