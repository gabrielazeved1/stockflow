import { fingerprint, MovementIntent } from './movement-intent';

const sale = { productId: 42, quantity: 1, reason: 'SALE' };

function sequentialKeys(): () => string {
  let next = 0;
  return () => `chave-${++next}`;
}

describe('MovementIntent', () => {
  it('should create the key as a uuid by default', () => {
    const key = new MovementIntent().send(sale);

    expect(key).toMatch(/^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/);
  });

  it.each([
    ['no response', 0],
    ['a timeout', 0],
    ['a server error', 500],
    ['a bad gateway', 502],
  ])('should reuse the key for the same content after %s', (_case, status) => {
    const intent = new MovementIntent(sequentialKeys());
    const first = intent.send(sale);
    intent.resolve(status);

    expect(intent.state).toBe('unknown');
    expect(intent.send({ ...sale })).toBe(first);
  });

  it('should use a new key when the content changes after an unknown outcome', () => {
    const intent = new MovementIntent(sequentialKeys());
    const first = intent.send(sale);
    intent.resolve(0);

    expect(intent.send({ ...sale, quantity: 2 })).not.toBe(first);
  });

  it.each([
    ['created', 201],
    ['replayed', 200],
    ['invalid', 400],
    ['key reused', 409],
    ['rule violated', 422],
    ['forbidden', 403],
  ])('should start a new intention after a definitive answer (%s)', (_case, status) => {
    const intent = new MovementIntent(sequentialKeys());
    const first = intent.send(sale);
    intent.resolve(status);

    expect(intent.state).toBe('settled');
    // duas vendas iguais seguidas são duas vendas
    expect(intent.send(sale)).not.toBe(first);
  });

  it('should keep the key of an intention never sent', () => {
    const intent = new MovementIntent(sequentialKeys());

    expect(intent.state).toBe('open');
    expect(intent.send(sale)).toBe('chave-1');
    expect(intent.state).toBe('pending');
  });

  it('should not depend on the order of the properties', () => {
    expect(fingerprint({ a: 1, b: { c: 2, d: [3, { e: 4, f: 5 }] } })).toBe(
      fingerprint({ b: { d: [3, { f: 5, e: 4 }], c: 2 }, a: 1 }),
    );
    expect(fingerprint({ a: 1 })).not.toBe(fingerprint({ a: 2 }));
  });
});
