export type IntentState = 'open' | 'pending' | 'unknown' | 'settled';

// rn21 e adr-0003: uma chave por intenção do usuário, reaproveitada só quando não se sabe se o servidor gravou
export class MovementIntent {
  private key: string;
  private sentFingerprint: string | null = null;
  private currentState: IntentState = 'open';

  constructor(private readonly newKey: () => string = () => crypto.randomUUID()) {
    this.key = newKey();
  }

  get state(): IntentState {
    return this.currentState;
  }

  // devolve a chave a usar no envio deste conteúdo
  send(body: object): string {
    const print = fingerprint(body);
    const contentChanged = this.currentState === 'unknown' && print !== this.sentFingerprint;
    if (this.currentState === 'settled' || contentChanged) {
      this.key = this.newKey();
    }
    this.sentFingerprint = print;
    this.currentState = 'pending';
    return this.key;
  }

  // status 0 é sem resposta ou tempo esgotado; 5xx pode ter gravado antes de falhar
  resolve(status: number): void {
    this.currentState = status === 0 || status >= 500 ? 'unknown' : 'settled';
  }
}

export function fingerprint(value: unknown): string {
  return JSON.stringify(sortKeys(value));
}

function sortKeys(value: unknown): unknown {
  if (Array.isArray(value)) {
    return value.map(sortKeys);
  }
  if (value !== null && typeof value === 'object') {
    return Object.fromEntries(
      Object.entries(value)
        .sort(([a], [b]) => a.localeCompare(b))
        .map(([key, item]) => [key, sortKeys(item)]),
    );
  }
  return value;
}
