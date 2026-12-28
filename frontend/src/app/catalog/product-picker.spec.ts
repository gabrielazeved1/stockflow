import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { FormControl, Validators } from '@angular/forms';
import { TestbedHarnessEnvironment } from '@angular/cdk/testing/testbed';
import { MatAutocompleteHarness } from '@angular/material/autocomplete/testing';
import { Page } from '../core/http/page';
import { Product } from './catalog-api';
import { ProductPick, ProductPicker } from './product-picker';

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

const SEARCH_DELAY_MS = 300;

function page(content: Product[]): Page<Product> {
  return { content, page: 0, size: 10, totalElements: content.length, totalPages: 1 };
}

function wait(ms: number): Promise<void> {
  return new Promise((resolve) => setTimeout(resolve, ms));
}

@Component({
  imports: [ProductPicker],
  template: `<app-product-picker [control]="control" [initialId]="initialId()" />`,
})
class Host {
  readonly control = new FormControl<ProductPick | null>(null, Validators.required);
  readonly initialId = signal<number | null>(null);
}

describe('ProductPicker', () => {
  let fixture: ComponentFixture<Host>;
  let backend: HttpTestingController;

  function input(): HTMLInputElement {
    const element = (fixture.nativeElement as HTMLElement).querySelector('input');
    if (!element) {
      throw new Error('campo de produto não encontrado');
    }
    return element;
  }

  function type(text: string): void {
    input().value = text;
    input().dispatchEvent(new Event('input'));
  }

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    backend = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(Host);
  });

  afterEach(() => {
    backend.verify();
  });

  it('should search active products after a pause of 300 ms with at least 2 characters', async () => {
    fixture.detectChanges();

    type('c');
    await wait(SEARCH_DELAY_MS + 50);
    backend.expectNone(() => true);

    type('ca');
    await wait(SEARCH_DELAY_MS - 150);
    type('caf');
    await wait(SEARCH_DELAY_MS + 50);

    const request = backend.expectOne((r) => r.url === '/api/v1/products');
    expect(request.request.params.get('q')).toBe('caf');
    expect(request.request.params.get('active')).toBe('true');
    expect(request.request.params.get('size')).toBe('10');
    request.flush(page([coffee]));
  });

  it('should list each product as sku and name and fill the control with the choice', async () => {
    fixture.detectChanges();
    type('caf');
    await wait(SEARCH_DELAY_MS + 50);
    backend.expectOne((r) => r.url === '/api/v1/products').flush(page([coffee]));
    await fixture.whenStable();

    const autocomplete = await TestbedHarnessEnvironment.loader(fixture).getHarness(MatAutocompleteHarness);
    await autocomplete.focus();
    const options = await autocomplete.getOptions();
    expect(await options[0].getText()).toBe('CAF-001 · Café em grãos');
    await options[0].click();

    expect(fixture.componentInstance.control.value).toEqual<ProductPick>({
      id: 42,
      sku: 'CAF-001',
      name: 'Café em grãos',
      unit: 'KG',
      active: true,
    });
    expect(input().value).toBe('CAF-001 · Café em grãos');
  });

  it('should clear the choice when the text is changed by hand', async () => {
    fixture.componentInstance.control.setValue({ id: 42, sku: 'CAF-001', name: 'Café', unit: 'KG', active: true });
    fixture.detectChanges();

    type('outro');

    expect(fixture.componentInstance.control.value).toBeNull();
    await wait(SEARCH_DELAY_MS + 50);
    backend.expectOne((r) => r.url === '/api/v1/products').flush(page([]));
  });

  it('should start with the product given by id', async () => {
    fixture.componentInstance.initialId.set(42);
    fixture.detectChanges();

    backend.expectOne('/api/v1/products/42').flush(coffee);
    await fixture.whenStable();

    expect(fixture.componentInstance.control.value?.id).toBe(42);
    expect(input().value).toBe('CAF-001 · Café em grãos');
  });
});
