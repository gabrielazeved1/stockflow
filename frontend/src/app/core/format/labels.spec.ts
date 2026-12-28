import {
  auditActionLabels,
  auditEntityLabels,
  isFractional,
  movementReasonLabels,
  movementTypeLabels,
  reasonsOf,
  requiresSupplier,
  roleLabels,
} from './labels';

describe('labels', () => {
  it('should map each movement type to the reasons the api accepts', () => {
    expect(reasonsOf('INBOUND')).toEqual(['PURCHASE', 'CUSTOMER_RETURN']);
    expect(reasonsOf('OUTBOUND')).toEqual([
      'SALE',
      'LOSS',
      'DAMAGE',
      'INTERNAL_USE',
      'RETURN_TO_SUPPLIER',
    ]);
    expect(reasonsOf('ADJUSTMENT')).toEqual(['INVENTORY_COUNT']);
  });

  it('should require a supplier only on purchase and return to supplier', () => {
    const withSupplier = Object.keys(movementReasonLabels).filter((reason) =>
      requiresSupplier(reason as keyof typeof movementReasonLabels),
    );

    expect(withSupplier).toEqual(['PURCHASE', 'RETURN_TO_SUPPLIER']);
  });

  it('should accept fractions only in kg, liter and meter', () => {
    expect(['UN', 'CX', 'PCT', 'KG', 'L', 'M'].filter((unit) => isFractional(unit as never))).toEqual(
      ['KG', 'L', 'M'],
    );
  });

  it('should label every enum in portuguese', () => {
    expect(roleLabels).toEqual({ ADMIN: 'Administrador', MANAGER: 'Gerente', OPERATOR: 'Operador' });
    expect(movementTypeLabels).toEqual({ INBOUND: 'Entrada', OUTBOUND: 'Saída', ADJUSTMENT: 'Ajuste' });
    expect(movementReasonLabels).toEqual({
      PURCHASE: 'Compra',
      CUSTOMER_RETURN: 'Devolução de cliente',
      SALE: 'Venda',
      LOSS: 'Perda ou furto',
      DAMAGE: 'Avaria',
      INTERNAL_USE: 'Uso interno',
      RETURN_TO_SUPPLIER: 'Devolução ao fornecedor',
      INVENTORY_COUNT: 'Contagem física',
    });
    expect(auditEntityLabels).toEqual({
      PRODUCT: 'Produto',
      CATEGORY: 'Categoria',
      SUPPLIER: 'Fornecedor',
      USER: 'Usuário',
    });
    expect(auditActionLabels).toEqual({
      CREATED: 'Criação',
      UPDATED: 'Alteração',
      ACTIVATED: 'Ativação',
      DEACTIVATED: 'Desativação',
    });
  });
});
