import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting, TestRequest } from '@angular/common/http/testing';
import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { Category, Product } from './catalog-api';
import { ProductForm } from './product-form';

@Component({ template: '' })
class Blank {}

const coffee: Product = {
  id: 42,
  sku: 'CAF-001',
  name: 'Café em grãos',
  unit: 'KG',
  minQuantity: 5,
  description: null,
  categoryId: 2,
  costPrice: 40.5,
  salePrice: 65.9,
  active: true,
  version: 3,
};

const drinks: Category = { id: 2, name: 'Bebidas', parentId: 1, active: true, version: 0, children: null };
const candy: Category = { id: 4, name: 'Doces', parentId: 1, active: false, version: 0, children: null };
const grocery: Category = { id: 1, name: 'Mercearia', parentId: null, active: true, version: 0, children: [drinks, candy] };
const cleaning: Category = { id: 3, name: 'Limpeza', parentId: null, active: false, version: 0, children: [] };

function problem(status: number, type: string, detail: string) {
  return [
    { type, title: 'Erro', status, detail },
    { status, statusText: 'Erro' },
  ] as const;
}

function settle(): Promise<void> {
  return new Promise((resolve) => setTimeout(resolve));
}

describe('ProductForm', () => {
  let harness: RouterTestingHarness;
  let backend: HttpTestingController;
  let router: Router;
  let element: HTMLElement;

  async function open(url: string): Promise<void> {
    await harness.navigateByUrl(url);
    element = harness.routeNativeElement as HTMLElement;
    backend.expectOne((r) => r.url === '/api/v1/categories').flush({
      content: [grocery, cleaning],
      page: 0,
      size: 100,
      totalElements: 2,
      totalPages: 1,
    });
    await settle();
    harness.detectChanges();
  }

  async function openEdit(product: Product = coffee): Promise<void> {
    await open(`/produtos/${product.id}/editar`);
    backend.expectOne(`/api/v1/products/${product.id}`).flush(product);
    await settle();
    harness.detectChanges();
  }

  function field(name: string): HTMLInputElement | HTMLTextAreaElement {
    const input = element.querySelector<HTMLInputElement | HTMLTextAreaElement>(`[name="${name}"]`);
    if (!input) {
      throw new Error(`campo ${name} não encontrado`);
    }
    return input;
  }

  function type(name: string, value: string): void {
    const input = field(name);
    input.value = value;
    input.dispatchEvent(new Event('input'));
    input.dispatchEvent(new Event('blur'));
    harness.detectChanges();
  }

  function choose(name: string, option: string): void {
    element.querySelector<HTMLElement>(`mat-select[name="${name}"]`)?.click();
    harness.detectChanges();
    const choice = Array.from(document.querySelectorAll<HTMLElement>('mat-option')).find(
      (candidate) => candidate.textContent?.trim() === option,
    );
    if (!choice) {
      throw new Error(`opção ${option} não encontrada`);
    }
    choice.click();
    harness.detectChanges();
  }

  function optionsOf(name: string): string[] {
    element.querySelector<HTMLElement>(`mat-select[name="${name}"]`)?.click();
    harness.detectChanges();
    const options = Array.from(document.querySelectorAll('mat-option'), (option) => option.textContent?.trim() ?? '');
    document.querySelector<HTMLElement>('.cdk-overlay-backdrop')?.click();
    harness.detectChanges();
    return options;
  }

  function button(label: string): HTMLButtonElement {
    const found = Array.from(element.querySelectorAll<HTMLButtonElement>('button')).find(
      (candidate) => candidate.textContent?.trim() === label,
    );
    if (!found) {
      throw new Error(`botão ${label} não encontrado`);
    }
    return found;
  }

  function save(): void {
    button('Salvar').click();
    harness.detectChanges();
  }

  function fillNewCoffee(): void {
    type('sku', ' caf-001 ');
    type('name', 'Café em grãos');
    choose('unit', 'KG');
    choose('category', 'Mercearia › Bebidas');
    type('costPrice', '40,5');
    type('salePrice', '1.065,9');
    type('minQuantity', '2,5');
  }

  function updateRequest(): TestRequest {
    return backend.expectOne((r) => r.url === '/api/v1/products/42' && r.method === 'PUT');
  }

  beforeEach(async () => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([
          { path: 'produtos/novo', component: ProductForm },
          { path: 'produtos/:id/editar', component: ProductForm },
          { path: 'produtos/:id', component: Blank },
        ]),
        provideHttpClient(),
        provideHttpClientTesting(),
      ],
    });
    harness = await RouterTestingHarness.create();
    backend = TestBed.inject(HttpTestingController);
    router = TestBed.inject(Router);
  });

  afterEach(() => {
    backend.verify();
  });

  describe('creation', () => {
    it('should create the product with numbers for the api and open its detail', async () => {
      await open('/produtos/novo');
      fillNewCoffee();

      save();

      const request = backend.expectOne((r) => r.url === '/api/v1/products' && r.method === 'POST');
      expect(request.request.body).toEqual({
        sku: 'caf-001',
        name: 'Café em grãos',
        unit: 'KG',
        minQuantity: 2.5,
        description: null,
        categoryId: 2,
        costPrice: 40.5,
        salePrice: 1065.9,
      });
      request.flush({ ...coffee, id: 77 });
      await settle();
      expect(router.url).toBe('/produtos/77');
    });

    it('should send prices left blank as absent and the minimum as zero by default', async () => {
      await open('/produtos/novo');
      type('sku', 'AGU-500');
      type('name', 'Água mineral 500 ml');
      choose('unit', 'UN');

      save();

      const request = backend.expectOne((r) => r.url === '/api/v1/products' && r.method === 'POST');
      expect(request.request.body).toEqual({
        sku: 'AGU-500',
        name: 'Água mineral 500 ml',
        unit: 'UN',
        minQuantity: 0,
        description: null,
        categoryId: null,
        costPrice: null,
        salePrice: null,
      });
      request.flush({ ...coffee, id: 78 });
      await settle();
    });

    it('should ask for sku, name and unit before sending', async () => {
      await open('/produtos/novo');

      save();

      const text = element.textContent ?? '';
      expect(text).toContain('Informe o SKU');
      expect(text).toContain('Informe o nome');
      expect(text).toContain('Escolha a unidade');
    });

    it('should refuse an sku that does not start with a letter or digit or has other symbols', async () => {
      await open('/produtos/novo');

      type('sku', '-CAF');
      expect(element.textContent).toContain('Use letras, números, ponto, hífen ou sublinhado, começando por letra ou número');
      type('sku', 'CAF 001');
      expect(element.textContent).toContain('Use letras, números, ponto, hífen ou sublinhado, começando por letra ou número');
      type('sku', 'A'.repeat(65));
      expect(element.textContent).toContain('No máximo 64 caracteres');
    });

    it('should check prices, the minimum by the unit, name and description sizes', async () => {
      await open('/produtos/novo');
      choose('unit', 'UN');

      type('costPrice', '-1');
      expect(element.textContent).toContain('Número inválido');
      type('salePrice', '1,23456');
      expect(element.textContent).toContain('No máximo 4 casas decimais');
      type('minQuantity', '1,5');
      expect(element.textContent).toContain('Este produto aceita só quantidades inteiras');
      type('name', 'x'.repeat(151));
      expect(element.textContent).toContain('No máximo 150 caracteres');
      type('description', 'x'.repeat(1001));
      expect(element.textContent).toContain('No máximo 1000 caracteres');
    });

    it('should accept a fractional minimum when the unit allows it', async () => {
      await open('/produtos/novo');
      choose('unit', 'KG');

      type('minQuantity', '0,125');

      expect(element.textContent).not.toContain('Este produto aceita só quantidades inteiras');
    });

    it('should offer only active categories, each subcategory under its root', async () => {
      await open('/produtos/novo');

      expect(optionsOf('category')).toEqual(['Sem categoria', 'Mercearia', 'Mercearia › Bebidas']);
    });

    it('should put a repeated sku on the sku field', async () => {
      await open('/produtos/novo');
      fillNewCoffee();
      save();

      backend
        .expectOne((r) => r.url === '/api/v1/products' && r.method === 'POST')
        .flush(...problem(409, '/problems/duplicate-resource', 'Já existe um produto com o SKU CAF-001'));
      await settle();
      harness.detectChanges();

      expect(element.querySelector('mat-error')?.textContent).toContain('SKU já cadastrado');
    });

    it('should keep the save button disabled while sending', async () => {
      await open('/produtos/novo');
      fillNewCoffee();

      save();

      expect(button('Salvar').disabled).toBe(true);
      backend
        .expectOne((r) => r.url === '/api/v1/products' && r.method === 'POST')
        .flush(...problem(422, '/problems/inactive-resource', 'Categoria inativa'));
      await settle();
      harness.detectChanges();
      expect(button('Salvar').disabled).toBe(false);
      expect(element.querySelector('[role="alert"]')?.textContent).toContain('Categoria inativa');
    });
  });

  describe('edition', () => {
    it('should fill the form and keep sku and unit read only', async () => {
      await openEdit();

      expect(field('sku').value).toBe('CAF-001');
      expect(field('sku').disabled).toBe(true);
      expect(element.querySelector('mat-select[name="unit"]')?.getAttribute('aria-disabled')).toBe('true');
      expect(field('name').value).toBe('Café em grãos');
      expect(field('costPrice').value).toBe('40,5');
      expect(field('salePrice').value).toBe('65,9');
      expect(field('minQuantity').value).toBe('5');
    });

    it('should send the changes with the version read, without sku and unit', async () => {
      await openEdit();
      type('name', 'Café em grãos especial');
      type('description', 'Torra média');

      save();

      const request = updateRequest();
      expect(request.request.body).toEqual({
        name: 'Café em grãos especial',
        description: 'Torra média',
        categoryId: 2,
        costPrice: 40.5,
        salePrice: 65.9,
        minQuantity: 5,
        version: 3,
      });
      request.flush({ ...coffee, name: 'Café em grãos especial', version: 4 });
      await settle();
      expect(router.url).toBe('/produtos/42');
    });

    it('should keep the current category even when it became inactive', async () => {
      await openEdit({ ...coffee, categoryId: 4 });

      expect(optionsOf('category')).toEqual(['Sem categoria', 'Mercearia', 'Mercearia › Bebidas', 'Mercearia › Doces']);
    });

    it('should warn about a change made by someone else and reload the current data', async () => {
      await openEdit();
      type('name', 'Meu nome');
      save();
      updateRequest().flush(...problem(409, '/problems/concurrent-modification', 'Versão desatualizada'));
      await settle();
      harness.detectChanges();

      expect(element.querySelector('[role="alert"]')?.textContent).toContain(
        'Este produto foi alterado por outra pessoa',
      );
      button('Recarregar dados atuais').click();
      backend.expectOne('/api/v1/products/42').flush({ ...coffee, name: 'Nome da outra pessoa', version: 5 });
      await settle();
      harness.detectChanges();

      expect(field('name').value).toBe('Nome da outra pessoa');
      expect(element.querySelector('[role="alert"]')).toBeNull();
      save();
      expect(updateRequest().request.body.version).toBe(5);
    });

    it('should explain why a product with stock cannot be deactivated', async () => {
      await openEdit();

      button('Desativar').click();
      const status = backend.expectOne('/api/v1/products/42/status');
      expect(status.request.body).toEqual({ active: false });
      status.flush(...problem(422, '/problems/business-rule-violation', 'Produto com saldo não pode ser desativado'));
      await settle();
      harness.detectChanges();

      expect(element.querySelector('[role="alert"]')?.textContent).toContain('Produto com saldo não pode ser desativado');
      expect(button('Desativar')).toBeTruthy();
    });

    it('should reactivate and keep editing with the new version', async () => {
      await openEdit({ ...coffee, active: false });

      button('Ativar').click();
      const status = backend.expectOne('/api/v1/products/42/status');
      expect(status.request.body).toEqual({ active: true });
      status.flush({ ...coffee, active: true, version: 4 });
      await settle();
      harness.detectChanges();

      expect(button('Desativar')).toBeTruthy();
      save();
      expect(updateRequest().request.body.version).toBe(4);
    });
  });
});
