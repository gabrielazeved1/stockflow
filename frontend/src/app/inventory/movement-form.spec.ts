import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting, TestRequest } from '@angular/common/http/testing';
import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { HarnessLoader } from '@angular/cdk/testing';
import { TestbedHarnessEnvironment } from '@angular/cdk/testing/testbed';
import { MatSelectHarness } from '@angular/material/select/testing';
import { provideRouter, Router } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { Product } from '../catalog/catalog-api';
import { CurrentUser } from '../core/auth/auth-api';
import { Session } from '../core/auth/session';
import { Balance, Movement } from './inventory-api';
import { MovementForm } from './movement-form';

@Component({ template: '' })
class Blank {}

const coffee: Product = {
  id: 42,
  sku: 'CAF-001',
  name: 'Café em grãos',
  unit: 'KG',
  minQuantity: 5,
  description: null,
  categoryId: 1,
  costPrice: 40,
  salePrice: 65.9,
  active: true,
  version: 3,
};

const water: Product = { ...coffee, id: 43, sku: 'AGU-500', name: 'Água mineral 500 ml', unit: 'UN' };

function balanceOf(product: Product, quantity: number): Balance {
  return {
    productId: product.id,
    sku: product.sku,
    name: product.name,
    unit: product.unit,
    quantity,
    minQuantity: product.minQuantity,
    belowMinimum: quantity < product.minQuantity,
    active: true,
    updatedAt: '2026-12-26T12:00:00Z',
  };
}

const recorded: Movement = {
  id: 1001,
  productId: 42,
  sku: 'CAF-001',
  productName: 'Café em grãos',
  type: 'INBOUND',
  reason: 'CUSTOMER_RETURN',
  quantityDelta: 1.5,
  balanceBefore: 2.5,
  balanceAfter: 4,
  countedQuantity: null,
  unitCost: null,
  notes: null,
  createdBy: 3,
  createdByName: 'Bruno Lima',
  occurredAt: '2026-12-26T12:00:00Z',
  supplierId: null,
  supplierName: null,
};

const manager: CurrentUser = {
  id: 3,
  name: 'Bruno Lima',
  email: 'bruno@stockflow.example',
  role: 'MANAGER',
  active: true,
  createdAt: '',
};

function settle(): Promise<void> {
  return new Promise((resolve) => setTimeout(resolve));
}

describe('MovementForm', () => {
  let harness: RouterTestingHarness;
  let backend: HttpTestingController;
  let router: Router;
  let loader: HarnessLoader;
  let element: HTMLElement;

  async function open(url: string, product = coffee, balance = 2.5): Promise<void> {
    await harness.navigateByUrl(url);
    element = harness.routeNativeElement as HTMLElement;
    loader = TestbedHarnessEnvironment.loader(harness.fixture);
    backend.expectOne(`/api/v1/products/${product.id}`).flush(product);
    await settle();
    if (!url.includes('tipo=entrada')) {
      backend.expectOne(`/api/v1/inventory/${product.id}`).flush(balanceOf(product, balance));
      await settle();
    }
    harness.detectChanges();
  }

  async function chooseReason(label: string): Promise<void> {
    const select = await loader.getHarness(MatSelectHarness.with({ selector: '[name="reason"]' }));
    await select.open();
    await select.clickOptions({ text: label });
  }

  async function reasonOptions(): Promise<string[]> {
    const select = await loader.getHarness(MatSelectHarness.with({ selector: '[name="reason"]' }));
    await select.open();
    const options = await select.getOptions();
    const labels = await Promise.all(options.map((option) => option.getText()));
    await select.close();
    return labels;
  }

  function field(name: string): HTMLInputElement | HTMLTextAreaElement | null {
    return element.querySelector<HTMLInputElement | HTMLTextAreaElement>(`[name="${name}"]`);
  }

  function type(name: string, value: string): void {
    const input = field(name);
    if (!input) {
      throw new Error(`campo ${name} não encontrado`);
    }
    input.value = value;
    input.dispatchEvent(new Event('input'));
    input.dispatchEvent(new Event('blur'));
    harness.detectChanges();
  }

  function submit(): HTMLButtonElement {
    const button = element.querySelector<HTMLButtonElement>('button[type="submit"]');
    if (!button) {
      throw new Error('botão de registrar não encontrado');
    }
    button.click();
    harness.detectChanges();
    return button;
  }

  function recordRequest(kind: string): TestRequest {
    return backend.expectOne(`/api/v1/stock-movements/${kind}`);
  }

  function text(): string {
    return element.textContent ?? '';
  }

  beforeEach(async () => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([
          { path: 'estoque', component: Blank },
          { path: 'movimentacoes/nova', component: MovementForm },
        ]),
        provideHttpClient(),
        provideHttpClientTesting(),
      ],
    });
    TestBed.inject(Session).signIn('token', manager);
    harness = await RouterTestingHarness.create();
    backend = TestBed.inject(HttpTestingController);
    router = TestBed.inject(Router);
  });

  afterEach(() => {
    backend.verify();
  });

  describe('fields', () => {
    it('should search the product typed when the form opens without one', async () => {
      await harness.navigateByUrl('/movimentacoes/nova?tipo=entrada');
      element = harness.routeNativeElement as HTMLElement;
      harness.detectChanges();

      type('product', 'Café');
      await new Promise((resolve) => setTimeout(resolve, 350));

      const search = backend.expectOne((request) => request.url === '/api/v1/products');
      expect(search.request.params.get('q')).toBe('Café');
      search.flush({ content: [coffee], page: 0, size: 10, totalElements: 1, totalPages: 1 });
    });

    it('should build an inbound form with the product filled in and only inbound reasons', async () => {
      await open('/movimentacoes/nova?tipo=entrada&produto=42');

      expect(element.querySelector('h1')?.textContent).toContain('Nova entrada');
      expect(field('product')?.value).toBe('CAF-001 · Café em grãos');
      expect(await reasonOptions()).toEqual(['Compra', 'Devolução de cliente']);
      expect(text()).not.toContain('Saldo atual');
    });

    it('should build an outbound form with only outbound reasons and the current balance', async () => {
      await open('/movimentacoes/nova?tipo=saida&produto=42');

      expect(element.querySelector('h1')?.textContent).toContain('Nova saída');
      expect(await reasonOptions()).toEqual([
        'Venda',
        'Perda ou furto',
        'Avaria',
        'Uso interno',
        'Devolução ao fornecedor',
      ]);
      expect(text()).toContain('Saldo atual: 2,5 KG');
    });

    it('should ask for supplier and unit cost on purchase and drop them on other reasons', async () => {
      await open('/movimentacoes/nova?tipo=entrada&produto=42');

      await chooseReason('Compra');
      expect(field('supplier')).not.toBeNull();
      expect(field('unitCost')).not.toBeNull();
      submit();
      expect(text()).toContain('Escolha um fornecedor da lista');
      expect(text()).toContain('Informe o custo unitário');

      await chooseReason('Devolução de cliente');
      expect(field('supplier')).toBeNull();
      expect(field('unitCost')).toBeNull();
    });

    it('should ask for the supplier on return to supplier, without unit cost', async () => {
      await open('/movimentacoes/nova?tipo=saida&produto=42');

      await chooseReason('Devolução ao fornecedor');

      expect(field('supplier')).not.toBeNull();
      expect(field('unitCost')).toBeNull();
    });

    it.each([
      ['', 'Informe a quantidade'],
      ['abc', 'Número inválido'],
      ['0', 'A quantidade deve ser maior que zero'],
      ['0,1255', 'No máximo 3 casas decimais'],
      ['123.456.789.012', 'No máximo 11 dígitos antes da vírgula'],
    ])('should refuse the quantity %j with "%s"', async (quantity, message) => {
      await open('/movimentacoes/nova?tipo=entrada&produto=42');
      await chooseReason('Devolução de cliente');

      type('quantity', quantity);
      submit();

      expect(text()).toContain(message);
    });

    it('should accept only whole quantities for a counted unit', async () => {
      await open('/movimentacoes/nova?tipo=entrada&produto=43', water);
      await chooseReason('Devolução de cliente');

      type('quantity', '1,5');

      expect(text()).toContain('Este produto aceita só quantidades inteiras');
    });

    it('should limit unit cost and notes', async () => {
      await open('/movimentacoes/nova?tipo=entrada&produto=42');
      await chooseReason('Compra');

      type('unitCost', '-1');
      type('notes', 'x'.repeat(501));
      submit();

      expect(text()).toContain('Número inválido');
      expect(text()).toContain('No máximo 500 caracteres');
    });

    it('should preview the adjustment and refuse a difference of zero', async () => {
      await open('/movimentacoes/nova?tipo=ajuste&produto=42');

      expect(element.querySelector('h1')?.textContent).toContain('Novo ajuste');
      expect(element.querySelector('[name="reason"]')).toBeNull();
      expect(text()).toContain('Saldo atual: 2,5 KG');

      type('countedQuantity', '9,75');
      expect(text()).toContain('Diferença: +7,25');

      type('countedQuantity', '1');
      expect(text()).toContain('Diferença: -1,5');

      type('countedQuantity', '2,5');
      type('justification', 'Contagem do fim do mês');
      submit();
      expect(text()).toContain('A contagem é igual ao saldo atual, não há diferença a ajustar');
      backend.expectNone('/api/v1/stock-movements/adjustments');
    });

    it('should require a justification of 10 characters besides the spaces around it', async () => {
      await open('/movimentacoes/nova?tipo=ajuste&produto=42');

      type('countedQuantity', '3');
      type('justification', '   curta    ');
      submit();

      expect(text()).toContain('A justificativa precisa de 10 a 500 caracteres');
      backend.expectNone('/api/v1/stock-movements/adjustments');
    });
  });

  describe('sending', () => {
    async function fillInbound(quantity = '1,5'): Promise<void> {
      await open('/movimentacoes/nova?tipo=entrada&produto=42');
      await chooseReason('Devolução de cliente');
      type('quantity', quantity);
    }

    it('should send the movement with a key and confirm it with the balances', async () => {
      await fillInbound();

      const button = submit();
      expect(button.disabled).toBe(true);
      const request = recordRequest('inbound');
      expect(request.request.body).toEqual({ productId: 42, quantity: 1.5, reason: 'CUSTOMER_RETURN' });
      expect(request.request.headers.get('Idempotency-Key')).toMatch(/^[0-9a-f-]{36}$/);
      request.flush(recorded, { status: 201, statusText: 'Created' });
      await settle();
      harness.detectChanges();

      const confirmation = element.querySelector('[role="status"]')?.textContent ?? '';
      expect(confirmation).toContain('Movimentação registrada');
      expect(confirmation).toContain('Saldo anterior: 2,5 KG');
      expect(confirmation).toContain('Saldo posterior: 4 KG');
      expect(button.disabled).toBe(false);
    });

    it('should confirm a replayed movement the same way', async () => {
      await fillInbound();

      submit();
      recordRequest('inbound').flush(recorded, {
        status: 200,
        statusText: 'OK',
        headers: { 'Idempotent-Replayed': 'true' },
      });
      await settle();
      harness.detectChanges();

      expect(element.querySelector('[role="status"]')?.textContent).toContain('Movimentação registrada');
    });

    it('should go back to the stock list with its filters when it came from there', async () => {
      await harness.navigateByUrl('/estoque?baixo=1&q=caf');
      await open('/movimentacoes/nova?tipo=saida&produto=42&origem=estoque');
      await chooseReason('Venda');
      type('quantity', '1');

      submit();
      recordRequest('outbound').flush({ ...recorded, type: 'OUTBOUND' }, { status: 201, statusText: 'Created' });
      await settle();

      expect(router.url).toBe('/estoque?baixo=1&q=caf');
    });

    it('should show the business message and keep what was typed', async () => {
      await open('/movimentacoes/nova?tipo=saida&produto=42');
      await chooseReason('Venda');
      type('quantity', '10');

      submit();
      recordRequest('outbound').flush(
        {
          type: '/problems/insufficient-stock',
          title: 'Saldo insuficiente',
          status: 422,
          detail: 'Saldo insuficiente para CAF-001: disponível 2,5, solicitado 10',
        },
        { status: 422, statusText: 'Unprocessable Entity' },
      );
      await settle();
      harness.detectChanges();

      expect(element.querySelector('[role="alert"]')?.textContent).toContain(
        'Saldo insuficiente para CAF-001: disponível 2,5, solicitado 10',
      );
      expect(field('quantity')?.value).toBe('10');
    });

    it('should put the field errors of the server next to each field', async () => {
      await fillInbound();

      submit();
      recordRequest('inbound').flush(
        {
          type: '/problems/validation-error',
          title: 'Dados inválidos',
          status: 400,
          detail: 'Um ou mais campos são inválidos',
          errors: [{ field: 'quantity', message: 'aceita no máximo 3 casas decimais' }],
        },
        { status: 400, statusText: 'Bad Request' },
      );
      await settle();
      harness.detectChanges();

      const quantityField = field('quantity')?.closest('mat-form-field');
      expect(quantityField?.textContent).toContain('aceita no máximo 3 casas decimais');
    });

    it('should resend with the same key after a network failure, and with a new one after a change', async () => {
      await fillInbound();

      submit();
      const first = recordRequest('inbound');
      const firstKey = first.request.headers.get('Idempotency-Key');
      first.error(new ProgressEvent('error'));
      await settle();
      harness.detectChanges();
      expect(element.querySelector('[role="alert"]')?.textContent).toContain(
        'Não foi possível confirmar o registro. Tente de novo.',
      );

      submit();
      const retry = recordRequest('inbound');
      expect(retry.request.headers.get('Idempotency-Key')).toBe(firstKey);
      retry.error(new ProgressEvent('error'));
      await settle();

      type('quantity', '2');
      submit();
      const changed = recordRequest('inbound');
      expect(changed.request.headers.get('Idempotency-Key')).not.toBe(firstKey);
      changed.flush(recorded, { status: 201, statusText: 'Created' });
      await settle();
    });

    it('should treat another identical movement after a success as a new one', async () => {
      await fillInbound();

      submit();
      const first = recordRequest('inbound');
      const firstKey = first.request.headers.get('Idempotency-Key');
      first.flush(recorded, { status: 201, statusText: 'Created' });
      await settle();
      harness.detectChanges();

      type('quantity', '1,5');
      submit();
      const second = recordRequest('inbound');
      expect(second.request.headers.get('Idempotency-Key')).not.toBe(firstKey);
      second.flush({ ...recorded, id: 1002 }, { status: 201, statusText: 'Created' });
      await settle();
    });
  });
});
