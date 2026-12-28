import { readFileSync } from 'node:fs';

export interface Credentials {
  email: string;
  password: string;
}

export interface E2eState {
  admin: Credentials;
  manager: Credentials;
  operator: Credentials;
  categoryId: number;
  subcategoryId: number;
  supplierId: number;
  products: {
    unit: number;
    bulk: number;
    inactive: number;
  };
}

export function stateFile(): string {
  const file = process.env['E2E_STATE_FILE'];
  if (!file) {
    throw new Error('E2E_STATE_FILE não definido: rode os testes pelo e2e/run.sh');
  }
  return file;
}

export function readState(): E2eState {
  return JSON.parse(readFileSync(stateFile(), 'utf8')) as E2eState;
}
