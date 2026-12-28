export type Role = 'ADMIN' | 'MANAGER' | 'OPERATOR';
export type MovementType = 'INBOUND' | 'OUTBOUND' | 'ADJUSTMENT';
export type MovementReason =
  | 'PURCHASE'
  | 'CUSTOMER_RETURN'
  | 'SALE'
  | 'LOSS'
  | 'DAMAGE'
  | 'INTERNAL_USE'
  | 'RETURN_TO_SUPPLIER'
  | 'INVENTORY_COUNT';
export type UnitOfMeasure = 'UN' | 'CX' | 'PCT' | 'KG' | 'L' | 'M';
export type AuditEntityType = 'PRODUCT' | 'CATEGORY' | 'SUPPLIER' | 'USER';
export type AuditAction = 'CREATED' | 'UPDATED' | 'ACTIVATED' | 'DEACTIVATED';

export const roleLabels: Record<Role, string> = {
  ADMIN: 'Administrador',
  MANAGER: 'Gerente',
  OPERATOR: 'Operador',
};

export const movementTypeLabels: Record<MovementType, string> = {
  INBOUND: 'Entrada',
  OUTBOUND: 'Saída',
  ADJUSTMENT: 'Ajuste',
};

export const movementReasonLabels: Record<MovementReason, string> = {
  PURCHASE: 'Compra',
  CUSTOMER_RETURN: 'Devolução de cliente',
  SALE: 'Venda',
  LOSS: 'Perda ou furto',
  DAMAGE: 'Avaria',
  INTERNAL_USE: 'Uso interno',
  RETURN_TO_SUPPLIER: 'Devolução ao fornecedor',
  INVENTORY_COUNT: 'Contagem física',
};

export const auditEntityLabels: Record<AuditEntityType, string> = {
  PRODUCT: 'Produto',
  CATEGORY: 'Categoria',
  SUPPLIER: 'Fornecedor',
  USER: 'Usuário',
};

export const auditActionLabels: Record<AuditAction, string> = {
  CREATED: 'Criação',
  UPDATED: 'Alteração',
  ACTIVATED: 'Ativação',
  DEACTIVATED: 'Desativação',
};

export const units: readonly UnitOfMeasure[] = ['UN', 'CX', 'PCT', 'KG', 'L', 'M'];

const reasonsByType: Record<MovementType, readonly MovementReason[]> = {
  INBOUND: ['PURCHASE', 'CUSTOMER_RETURN'],
  OUTBOUND: ['SALE', 'LOSS', 'DAMAGE', 'INTERNAL_USE', 'RETURN_TO_SUPPLIER'],
  ADJUSTMENT: ['INVENTORY_COUNT'],
};

export function reasonsOf(type: MovementType): readonly MovementReason[] {
  return reasonsByType[type];
}

// rn18: espelha MovementReason.requiresSupplier do backend
export function requiresSupplier(reason: MovementReason): boolean {
  return reason === 'PURCHASE' || reason === 'RETURN_TO_SUPPLIER';
}

// rn23: espelha UnitOfMeasure.fractional do backend
export function isFractional(unit: UnitOfMeasure): boolean {
  return unit === 'KG' || unit === 'L' || unit === 'M';
}
