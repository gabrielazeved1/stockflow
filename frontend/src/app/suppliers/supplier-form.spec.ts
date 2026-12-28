import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting, TestRequest } from '@angular/common/http/testing';
import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { Supplier } from './suppliers-api';
import { SupplierForm } from './supplier-form';

@Component({ template: '' })
class Blank {}

const harvest: Supplier = {
  id: 15,
  legalName: 'Distribuidora Boa Safra Ltda',
  contactName: 'Carlos Lima',
  cnpj: '11222333000181',
  email: 'contato@boasafra.example',
  phone: '(41) 3000-0000',
  address: {
    street: 'Rua das Flores',
    number: '120',
    complement: null,
    district: 'Centro',
    city: 'Curitiba',
    state: 'PR',
    zipCode: '80010000',
  },
  active: true,
  version: 4,
};

function problem(status: number, type: string, detail: string, errors: { field: string; message: string }[] = []) {
  return [
    { type, title: 'Erro', status, detail, errors },
    { status, statusText: 'Erro' },
  ] as const;
}

function settle(): Promise<void> {
  return new Promise((resolve) => setTimeout(resolve));
}

describe('SupplierForm', () => {
  let harness: RouterTestingHarness;
  let backend: HttpTestingController;
  let router: Router;
  let element: HTMLElement;

  async function open(url: string): Promise<void> {
    await harness.navigateByUrl(url);
    element = harness.routeNativeElement as HTMLElement;
    harness.detectChanges();
  }

  async function openEdit(supplier: Supplier = harvest): Promise<void> {
    await open(`/fornecedores/${supplier.id}/editar`);
    backend.expectOne(`/api/v1/suppliers/${supplier.id}`).flush(supplier);
    await settle();
    harness.detectChanges();
  }

  function field(name: string): HTMLInputElement {
    const input = element.querySelector<HTMLInputElement>(`[name="${name}"]`);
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

  function createRequest(): TestRequest {
    return backend.expectOne((r) => r.url === '/api/v1/suppliers' && r.method === 'POST');
  }

  function updateRequest(): TestRequest {
    return backend.expectOne((r) => r.url === '/api/v1/suppliers/15' && r.method === 'PUT');
  }

  beforeEach(async () => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([
          { path: 'fornecedores/novo', component: SupplierForm },
          { path: 'fornecedores/:id/editar', component: SupplierForm },
          { path: 'fornecedores', component: Blank },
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
    it('should create the supplier with the whole address and go back to the list', async () => {
      await open('/fornecedores/novo');
      type('legalName', ' Distribuidora Boa Safra Ltda ');
      type('contactName', 'Carlos Lima');
      type('cnpj', '11.222.333/0001-81');
      type('email', 'contato@boasafra.example');
      type('phone', '(41) 3000-0000');
      type('street', 'Rua das Flores');
      type('number', '120');
      type('district', 'Centro');
      type('city', 'Curitiba');
      choose('state', 'PR');
      type('zipCode', '80010-000');

      save();

      const request = createRequest();
      expect(request.request.body).toEqual({
        legalName: 'Distribuidora Boa Safra Ltda',
        contactName: 'Carlos Lima',
        cnpj: '11222333000181',
        email: 'contato@boasafra.example',
        phone: '(41) 3000-0000',
        address: {
          street: 'Rua das Flores',
          number: '120',
          complement: null,
          district: 'Centro',
          city: 'Curitiba',
          state: 'PR',
          zipCode: '80010000',
        },
      });
      request.flush({ ...harvest, id: 20 });
      await settle();
      expect(router.url).toBe('/fornecedores');
    });

    it('should send only the legal name when nothing else was filled', async () => {
      await open('/fornecedores/novo');
      type('legalName', 'Atacado Sem Cadastro Ltda');

      save();

      const request = createRequest();
      expect(request.request.body).toEqual({
        legalName: 'Atacado Sem Cadastro Ltda',
        contactName: null,
        cnpj: null,
        email: null,
        phone: null,
        address: null,
      });
      request.flush({ ...harvest, id: 21 });
      await settle();
    });

    it('should ask for the legal name', async () => {
      await open('/fornecedores/novo');

      save();

      expect(element.textContent).toContain('Informe a razão social');
    });

    it('should refuse a cnpj whose check digits do not match before sending', async () => {
      await open('/fornecedores/novo');
      type('legalName', 'Distribuidora Boa Safra Ltda');
      type('cnpj', '11.222.333/0001-82');

      save();

      expect(element.textContent).toContain('CNPJ inválido');
    });

    it('should check the e-mail, the zip code and the sizes of each field', async () => {
      await open('/fornecedores/novo');

      type('email', 'contato@');
      expect(element.textContent).toContain('E-mail inválido');
      type('zipCode', '8001-000');
      expect(element.textContent).toContain('O CEP tem 8 dígitos');
      type('legalName', 'x'.repeat(151));
      expect(element.textContent).toContain('No máximo 150 caracteres');
      type('contactName', 'x'.repeat(121));
      expect(element.textContent).toContain('No máximo 120 caracteres');
      type('phone', '1'.repeat(31));
      expect(element.textContent).toContain('No máximo 30 caracteres');
      type('number', '1'.repeat(21));
      expect(element.textContent).toContain('No máximo 20 caracteres');
    });

    it('should accept the zip code with or without hyphen', async () => {
      await open('/fornecedores/novo');

      type('zipCode', '80010000');
      expect(element.textContent).not.toContain('O CEP tem 8 dígitos');
      type('zipCode', '80010-000');
      expect(element.textContent).not.toContain('O CEP tem 8 dígitos');
    });

    it('should offer the 27 states', async () => {
      await open('/fornecedores/novo');

      element.querySelector<HTMLElement>('mat-select[name="state"]')?.click();
      harness.detectChanges();
      const states = Array.from(document.querySelectorAll('mat-option'), (option) => option.textContent?.trim());

      expect(states.filter((state) => state !== 'Não informada')).toHaveLength(27);
      expect(states).toContain('DF');
      expect(states).toContain('TO');
    });

    it('should put a repeated cnpj on the cnpj field', async () => {
      await open('/fornecedores/novo');
      type('legalName', 'Outra Razão Ltda');
      type('cnpj', '11222333000181');
      save();

      createRequest().flush(...problem(409, '/problems/duplicate-resource', 'Já existe um fornecedor com este CNPJ'));
      await settle();
      harness.detectChanges();

      expect(element.querySelector('mat-error')?.textContent).toContain('CNPJ já cadastrado');
    });

    it('should put the field errors of the server on each field, address included', async () => {
      await open('/fornecedores/novo');
      type('legalName', 'Outra Razão Ltda');
      save();

      createRequest().flush(
        ...problem(400, '/problems/validation-error', 'Um ou mais campos são inválidos.', [
          { field: 'address.city', message: 'tamanho deve ser entre 0 e 100' },
        ]),
      );
      await settle();
      harness.detectChanges();

      expect(element.querySelector('mat-error')?.textContent).toContain('tamanho deve ser entre 0 e 100');
    });

    it('should keep the save button disabled while sending', async () => {
      await open('/fornecedores/novo');
      type('legalName', 'Outra Razão Ltda');

      save();

      expect(button('Salvar').disabled).toBe(true);
      createRequest().error(new ProgressEvent('error'));
      await settle();
      harness.detectChanges();
      expect(button('Salvar').disabled).toBe(false);
      expect(element.querySelector('[role="alert"]')?.textContent).toContain('Não foi possível falar com o servidor');
    });
  });

  describe('edition', () => {
    it('should fill the form with the cnpj punctuated', async () => {
      await openEdit();

      expect(field('legalName').value).toBe('Distribuidora Boa Safra Ltda');
      expect(field('cnpj').value).toBe('11.222.333/0001-81');
      expect(field('zipCode').value).toBe('80010000');
      expect(field('complement').value).toBe('');
    });

    it('should send the changes with the version read', async () => {
      await openEdit();
      type('contactName', 'Marta Souza');

      save();

      const request = updateRequest();
      expect(request.request.body).toEqual({
        legalName: 'Distribuidora Boa Safra Ltda',
        contactName: 'Marta Souza',
        cnpj: '11222333000181',
        email: 'contato@boasafra.example',
        phone: '(41) 3000-0000',
        address: harvest.address,
        version: 4,
      });
      request.flush({ ...harvest, contactName: 'Marta Souza', version: 5 });
      await settle();
      expect(router.url).toBe('/fornecedores');
    });

    it('should warn about a change made by someone else and reload the current data', async () => {
      await openEdit();
      type('contactName', 'Marta Souza');
      save();
      updateRequest().flush(...problem(409, '/problems/concurrent-modification', 'Versão desatualizada'));
      await settle();
      harness.detectChanges();

      expect(element.querySelector('[role="alert"]')?.textContent).toContain(
        'Este fornecedor foi alterado por outra pessoa',
      );
      button('Recarregar dados atuais').click();
      backend.expectOne('/api/v1/suppliers/15').flush({ ...harvest, contactName: 'João Prado', version: 6 });
      await settle();
      harness.detectChanges();

      expect(field('contactName').value).toBe('João Prado');
      save();
      expect(updateRequest().request.body.version).toBe(6);
    });
  });
});
