import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { Movement } from './inventory-api';
import { MovementDetail } from './movement-detail';

const purchase: Movement = {
  id: 1001,
  productId: 42,
  sku: 'CAF-001',
  productName: 'Café em grãos',
  type: 'INBOUND',
  reason: 'PURCHASE',
  quantityDelta: 10,
  balanceBefore: 2.5,
  balanceAfter: 12.5,
  countedQuantity: null,
  unitCost: 40.5,
  notes: 'Pedido 123 recebido na doca 2',
  createdBy: 7,
  createdByName: 'Ana Souza',
  occurredAt: '2026-12-26T12:00:00Z',
  supplierId: 15,
  supplierName: 'Distribuidora Boa Safra Ltda',
};

const adjustment: Movement = {
  ...purchase,
  id: 1002,
  type: 'ADJUSTMENT',
  reason: 'INVENTORY_COUNT',
  quantityDelta: -1.5,
  balanceBefore: 12.5,
  balanceAfter: 11,
  countedQuantity: 11,
  unitCost: null,
  notes: 'Contagem do fim do mês',
  supplierId: null,
  supplierName: null,
};

function settle(): Promise<void> {
  return new Promise((resolve) => setTimeout(resolve));
}

describe('MovementDetail', () => {
  let harness: RouterTestingHarness;
  let backend: HttpTestingController;

  async function open(id: number, respond: (url: string) => void): Promise<string> {
    await harness.navigateByUrl(`/movimentacoes/${id}`);
    respond(`/api/v1/stock-movements/${id}`);
    await settle();
    harness.detectChanges();
    return (harness.routeNativeElement as HTMLElement).textContent ?? '';
  }

  beforeEach(async () => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([{ path: 'movimentacoes/:id', component: MovementDetail }]),
        provideHttpClient(),
        provideHttpClientTesting(),
      ],
    });
    harness = await RouterTestingHarness.create();
    backend = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    backend.verify();
  });

  it('should show every field of a purchase, with supplier, unit cost and notes', async () => {
    const text = await open(1001, (url) => backend.expectOne(url).flush(purchase));

    for (const expected of [
      'Movimentação 1001',
      'CAF-001 · Café em grãos',
      'Entrada',
      'Compra',
      '+10',
      '2,5',
      '12,5',
      'Ana Souza',
      '26/12/2026 09:00',
      'Distribuidora Boa Safra Ltda',
      'R$\u00a040,50',
      'Pedido 123 recebido na doca 2',
    ]) {
      expect(text).toContain(expected);
    }
    expect(text).not.toContain('Quantidade contada');
  });

  it('should show the counted quantity and the justification of an adjustment', async () => {
    const text = await open(1002, (url) => backend.expectOne(url).flush(adjustment));

    expect(text).toContain('Quantidade contada');
    expect(text).toContain('Justificativa');
    expect(text).toContain('Contagem do fim do mês');
    expect(text).not.toContain('Fornecedor');
    expect(text).not.toContain('Custo unitário');
  });

  it('should say when the movement does not exist', async () => {
    const text = await open(999, (url) =>
      backend.expectOne(url).flush(
        { type: '/problems/not-found', title: 'Não encontrado', status: 404, detail: 'Movimentação 999 não encontrada' },
        { status: 404, statusText: 'Not Found' },
      ),
    );

    expect(text).toContain('Movimentação não encontrada');
  });
});
