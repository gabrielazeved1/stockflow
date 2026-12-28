import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { FormControl, Validators } from '@angular/forms';
import { TestbedHarnessEnvironment } from '@angular/cdk/testing/testbed';
import { MatAutocompleteHarness } from '@angular/material/autocomplete/testing';
import { Page } from '../core/http/page';
import { SupplierPick, SupplierPicker } from './supplier-picker';
import { Supplier } from './suppliers-api';

const distributor: Supplier = {
  id: 15,
  legalName: 'Distribuidora Boa Safra Ltda',
  contactName: null,
  cnpj: '11222333000181',
  email: null,
  phone: null,
  address: null,
  active: true,
  version: 0,
};

const SEARCH_DELAY_MS = 300;

function page(content: Supplier[]): Page<Supplier> {
  return { content, page: 0, size: 10, totalElements: content.length, totalPages: 1 };
}

function wait(ms: number): Promise<void> {
  return new Promise((resolve) => setTimeout(resolve, ms));
}

@Component({
  imports: [SupplierPicker],
  template: `<app-supplier-picker [control]="control" />`,
})
class Host {
  readonly control = new FormControl<SupplierPick | null>(null, Validators.required);
}

describe('SupplierPicker', () => {
  let fixture: ComponentFixture<Host>;
  let backend: HttpTestingController;

  function type(text: string): void {
    const input = (fixture.nativeElement as HTMLElement).querySelector('input');
    if (!input) {
      throw new Error('campo de fornecedor não encontrado');
    }
    input.value = text;
    input.dispatchEvent(new Event('input'));
  }

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    backend = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(Host);
    fixture.detectChanges();
  });

  afterEach(() => {
    backend.verify();
  });

  it('should search active suppliers after a pause, with at least 2 characters', async () => {
    type('b');
    await wait(SEARCH_DELAY_MS + 50);
    backend.expectNone(() => true);

    type('boa');
    await wait(SEARCH_DELAY_MS + 50);

    const request = backend.expectOne((r) => r.url === '/api/v1/suppliers');
    expect(request.request.params.get('q')).toBe('boa');
    expect(request.request.params.get('active')).toBe('true');
    expect(request.request.params.get('size')).toBe('10');
    request.flush(page([distributor]));
  });

  it('should list the legal name and fill the control with the choice', async () => {
    type('boa');
    await wait(SEARCH_DELAY_MS + 50);
    backend.expectOne((r) => r.url === '/api/v1/suppliers').flush(page([distributor]));
    await fixture.whenStable();

    const autocomplete = await TestbedHarnessEnvironment.loader(fixture).getHarness(MatAutocompleteHarness);
    await autocomplete.focus();
    const options = await autocomplete.getOptions();
    expect(await options[0].getText()).toBe('Distribuidora Boa Safra Ltda');
    await options[0].click();

    expect(fixture.componentInstance.control.value).toEqual<SupplierPick>({
      id: 15,
      legalName: 'Distribuidora Boa Safra Ltda',
    });
  });

  it('should clear the choice when the text is changed by hand', async () => {
    fixture.componentInstance.control.setValue({ id: 15, legalName: 'Distribuidora Boa Safra Ltda' });

    type('outra');

    expect(fixture.componentInstance.control.value).toBeNull();
    await wait(SEARCH_DELAY_MS + 50);
    backend.expectOne((r) => r.url === '/api/v1/suppliers').flush(page([]));
  });
});
