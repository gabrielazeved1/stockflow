import { HttpErrorResponse } from '@angular/common/http';
import { Component, computed, inject } from '@angular/core';
import { rxResource, toSignal } from '@angular/core/rxjs-interop';
import { MatButtonModule } from '@angular/material/button';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { map } from 'rxjs';
import { formatDateTime } from '../core/format/dates';
import { formatMoney, formatQuantityWithoutUnit } from '../core/format/decimal';
import { movementReasonLabels, movementTypeLabels } from '../core/format/labels';
import { problemOf } from '../core/http/problem';
import { InventoryApi, Movement } from './inventory-api';

interface Line {
  label: string;
  value: string;
}

@Component({
  selector: 'app-movement-detail',
  imports: [MatButtonModule, MatProgressBarModule, RouterLink],
  templateUrl: './movement-detail.html',
  styleUrl: './movement-detail.scss',
})
export class MovementDetail {
  private readonly api = inject(InventoryApi);
  private readonly id = toSignal(inject(ActivatedRoute).paramMap.pipe(map((params) => Number(params.get('id')))), {
    requireSync: true,
  });

  protected readonly movement = rxResource({
    params: () => this.id(),
    stream: ({ params }) => this.api.getMovement(params),
  });
  protected readonly notFound = computed(() => {
    const error = this.movement.error();
    return error instanceof HttpErrorResponse && error.status === 404;
  });
  protected readonly failure = computed(() => {
    const error = this.movement.error();
    return error && !this.notFound() ? problemOf(error).detail : null;
  });
  protected readonly lines = computed(() => (this.movement.hasValue() ? linesOf(this.movement.value()) : []));
}

// só aparecem os campos que a movimentação tem: fornecedor e custo na compra, contagem no ajuste
function linesOf(movement: Movement): Line[] {
  const adjustment = movement.type === 'ADJUSTMENT';
  const lines: (Line | null)[] = [
    { label: 'Produto', value: `${movement.sku} · ${movement.productName}` },
    { label: 'Tipo', value: movementTypeLabels[movement.type] },
    { label: 'Motivo', value: movementReasonLabels[movement.reason] },
    { label: 'Quantidade', value: formatQuantityWithoutUnit(movement.quantityDelta, { signed: true }) },
    { label: 'Saldo anterior', value: formatQuantityWithoutUnit(movement.balanceBefore) },
    { label: 'Saldo posterior', value: formatQuantityWithoutUnit(movement.balanceAfter) },
    movement.countedQuantity !== null
      ? { label: 'Quantidade contada', value: formatQuantityWithoutUnit(movement.countedQuantity) }
      : null,
    movement.supplierName ? { label: 'Fornecedor', value: movement.supplierName } : null,
    movement.unitCost !== null ? { label: 'Custo unitário', value: formatMoney(movement.unitCost) } : null,
    movement.notes ? { label: adjustment ? 'Justificativa' : 'Observação', value: movement.notes } : null,
    { label: 'Registrado por', value: movement.createdByName },
    { label: 'Data', value: formatDateTime(movement.occurredAt) },
  ];
  return lines.filter((line): line is Line => line !== null);
}
