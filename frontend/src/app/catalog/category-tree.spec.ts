import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting, TestRequest } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { Page } from '../core/http/page';
import { Category } from './catalog-api';
import { CategoryTree } from './category-tree';

const drinks: Category = { id: 2, name: 'Bebidas', parentId: 1, active: true, version: 0, children: null };
const grocery: Category = { id: 1, name: 'Mercearia', parentId: null, active: true, version: 3, children: [drinks] };
const cleaning: Category = { id: 3, name: 'Limpeza', parentId: null, active: false, version: 1, children: [] };
const bakery: Category = { id: 5, name: 'Padaria', parentId: null, active: true, version: 0, children: [] };

function page(content: Category[], pageNumber = 0, totalPages = 1): Page<Category> {
  return { content, page: pageNumber, size: 100, totalElements: content.length, totalPages };
}

function problem(status: number, type: string, detail: string) {
  return [
    { type, title: 'Erro', status, detail },
    { status, statusText: 'Erro' },
  ] as const;
}

function settle(): Promise<void> {
  return new Promise((resolve) => setTimeout(resolve));
}

describe('CategoryTree', () => {
  let harness: RouterTestingHarness;
  let backend: HttpTestingController;
  let element: HTMLElement;

  async function open(roots: Category[] = [grocery, cleaning, bakery]): Promise<void> {
    await harness.navigateByUrl('/categorias');
    element = harness.routeNativeElement as HTMLElement;
    await respondTree(roots);
  }

  async function respondTree(roots: Category[]): Promise<void> {
    treeRequest().flush(page(roots));
    await settle();
    harness.detectChanges();
  }

  function treeRequest(): TestRequest {
    return backend.expectOne((r) => r.url === '/api/v1/categories' && r.method === 'GET');
  }

  function nodeOf(name: string): HTMLElement {
    const node = Array.from(element.querySelectorAll<HTMLElement>('.node')).find(
      (candidate) => candidate.querySelector('.name')?.textContent?.trim() === name,
    );
    if (!node) {
      throw new Error(`categoria ${name} não encontrada`);
    }
    return node;
  }

  function buttonIn(container: ParentNode, label: string): HTMLButtonElement {
    const found = Array.from(container.querySelectorAll<HTMLButtonElement>('button')).find(
      (candidate) => candidate.textContent?.trim() === label,
    );
    if (!found) {
      throw new Error(`botão ${label} não encontrado`);
    }
    return found;
  }

  async function click(button: HTMLButtonElement): Promise<void> {
    button.click();
    harness.detectChanges();
    await settle();
    harness.detectChanges();
  }

  function dialog(): HTMLElement {
    const found = document.querySelector<HTMLElement>('mat-dialog-container');
    if (!found) {
      throw new Error('diálogo não aberto');
    }
    return found;
  }

  function typeName(value: string): void {
    const input = dialog().querySelector<HTMLInputElement>('input[name="name"]');
    if (!input) {
      throw new Error('campo de nome não encontrado');
    }
    input.value = value;
    input.dispatchEvent(new Event('input'));
    input.dispatchEvent(new Event('blur'));
    harness.detectChanges();
  }

  function parentOptions(): string[] {
    dialog().querySelector<HTMLElement>('mat-select[name="parent"]')?.click();
    harness.detectChanges();
    const options = Array.from(document.querySelectorAll('mat-option'), (option) => option.textContent?.trim() ?? '');
    document.querySelector<HTMLElement>('.cdk-overlay-backdrop.cdk-overlay-transparent-backdrop')?.click();
    harness.detectChanges();
    return options;
  }

  function chooseParent(label: string): void {
    dialog().querySelector<HTMLElement>('mat-select[name="parent"]')?.click();
    harness.detectChanges();
    Array.from(document.querySelectorAll<HTMLElement>('mat-option'))
      .find((option) => option.textContent?.trim() === label)
      ?.click();
    harness.detectChanges();
  }

  // o diálogo sai do documento só depois da animação de saída
  async function closed(): Promise<boolean> {
    for (let attempt = 0; attempt < 20 && document.querySelector('mat-dialog-container'); attempt++) {
      await new Promise((resolve) => setTimeout(resolve, 50));
      harness.detectChanges();
    }
    return document.querySelector('mat-dialog-container') === null;
  }

  async function save(): Promise<void> {
    await click(buttonIn(dialog(), 'Salvar'));
  }

  beforeEach(async () => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([{ path: 'categorias', component: CategoryTree }]),
        provideHttpClient(),
        provideHttpClientTesting(),
      ],
    });
    harness = await RouterTestingHarness.create();
    backend = TestBed.inject(HttpTestingController);
  });

  afterEach(async () => {
    document.querySelectorAll('mat-dialog-container').forEach((container) => container.remove());
    backend.verify();
  });

  it('should show the roots with their subcategories and the status of each one', async () => {
    await open();

    expect(nodeOf('Mercearia').textContent).toContain('Ativa');
    expect(nodeOf('Bebidas').textContent).toContain('Ativa');
    expect(nodeOf('Limpeza').textContent).toContain('Inativa');
    expect(element.querySelectorAll('[role="tree"]').length).toBe(1);
  });

  it('should read every page of the tree', async () => {
    await harness.navigateByUrl('/categorias');
    element = harness.routeNativeElement as HTMLElement;

    backend
      .expectOne((r) => r.url === '/api/v1/categories' && r.params.get('page') === '0')
      .flush(page([grocery], 0, 2));
    backend
      .expectOne((r) => r.url === '/api/v1/categories' && r.params.get('page') === '1')
      .flush(page([cleaning], 1, 2));
    await settle();
    harness.detectChanges();

    expect(nodeOf('Mercearia')).toBeTruthy();
    expect(nodeOf('Limpeza')).toBeTruthy();
  });

  it('should create a root category and reload the tree', async () => {
    await open();

    await click(buttonIn(element, 'Nova categoria'));
    typeName('Hortifruti');
    await save();

    const request = backend.expectOne((r) => r.url === '/api/v1/categories' && r.method === 'POST');
    expect(request.request.body).toEqual({ name: 'Hortifruti', parentId: null });
    request.flush({ id: 9, name: 'Hortifruti', parentId: null, active: true, version: 0, children: null });
    await settle();
    await respondTree([grocery, cleaning, bakery]);
    expect(await closed()).toBe(true);
  });

  it('should offer as parent only the active roots, so there is no third level', async () => {
    await open();

    await click(buttonIn(element, 'Nova categoria'));

    expect(parentOptions()).toEqual(['Nenhuma (categoria raiz)', 'Mercearia', 'Padaria']);
  });

  it('should create a subcategory under the root chosen from its row', async () => {
    await open();

    await click(buttonIn(nodeOf('Mercearia'), 'Nova subcategoria'));
    typeName('Laticínios');
    await save();

    const request = backend.expectOne((r) => r.url === '/api/v1/categories' && r.method === 'POST');
    expect(request.request.body).toEqual({ name: 'Laticínios', parentId: 1 });
    request.flush({ id: 10, name: 'Laticínios', parentId: 1, active: true, version: 0, children: null });
    await settle();
    await respondTree([grocery, cleaning, bakery]);
  });

  it('should not offer subcategories for an inactive or a child category', async () => {
    await open();

    expect(nodeOf('Limpeza').textContent).not.toContain('Nova subcategoria');
    expect(nodeOf('Bebidas').textContent).not.toContain('Nova subcategoria');
  });

  it('should edit a subcategory moving it to another root, sending the version', async () => {
    await open();

    await click(buttonIn(nodeOf('Bebidas'), 'Editar'));
    expect(dialog().querySelector<HTMLInputElement>('input[name="name"]')?.value).toBe('Bebidas');
    typeName('Bebidas frias');
    chooseParent('Padaria');
    await save();

    const request = backend.expectOne('/api/v1/categories/2');
    expect(request.request.method).toBe('PUT');
    expect(request.request.body).toEqual({ name: 'Bebidas frias', parentId: 5, version: 0 });
    request.flush({ ...drinks, name: 'Bebidas frias', parentId: 5, version: 1 });
    await settle();
    await respondTree([grocery, cleaning, bakery]);
  });

  it('should not offer a parent to a category that has subcategories', async () => {
    await open();

    await click(buttonIn(nodeOf('Mercearia'), 'Editar'));

    expect(dialog().querySelector('mat-select[name="parent"]')).toBeNull();
    expect(dialog().textContent).toContain('Uma categoria com subcategorias não pode ficar abaixo de outra');
    typeName('Mercearia geral');
    await save();
    const request = backend.expectOne('/api/v1/categories/1');
    expect(request.request.body).toEqual({ name: 'Mercearia geral', parentId: null, version: 3 });
    request.flush({ ...grocery, name: 'Mercearia geral', version: 4 });
    await settle();
    await respondTree([grocery, cleaning, bakery]);
  });

  it('should not offer a root without subcategories as its own parent', async () => {
    await open();

    await click(buttonIn(nodeOf('Padaria'), 'Editar'));

    expect(parentOptions()).toEqual(['Nenhuma (categoria raiz)', 'Mercearia']);
  });

  it('should ask for a name of up to 120 characters', async () => {
    await open();
    await click(buttonIn(element, 'Nova categoria'));

    await save();
    expect(dialog().textContent).toContain('Informe o nome');
    typeName('x'.repeat(121));
    expect(dialog().textContent).toContain('No máximo 120 caracteres');
  });

  it('should put a repeated name among siblings on the name field', async () => {
    await open();
    await click(buttonIn(element, 'Nova categoria'));
    typeName('Mercearia');
    await save();

    backend
      .expectOne((r) => r.url === '/api/v1/categories' && r.method === 'POST')
      .flush(...problem(409, '/problems/duplicate-resource', 'Já existe a categoria Mercearia neste nível'));
    await settle();
    harness.detectChanges();

    expect(dialog().querySelector('mat-error')?.textContent).toContain('Já existe uma categoria com esse nome neste nível');
  });

  it('should keep the save button disabled while sending', async () => {
    await open();
    await click(buttonIn(element, 'Nova categoria'));
    typeName('Hortifruti');

    await save();

    expect(buttonIn(dialog(), 'Salvar').disabled).toBe(true);
    backend
      .expectOne((r) => r.url === '/api/v1/categories' && r.method === 'POST')
      .flush(...problem(422, '/problems/inactive-resource', 'Categoria pai inativa'));
    await settle();
    harness.detectChanges();
    expect(buttonIn(dialog(), 'Salvar').disabled).toBe(false);
    expect(dialog().querySelector('[role="alert"]')?.textContent).toContain('Categoria pai inativa');
  });

  it('should warn about a change made by someone else and reload the tree', async () => {
    await open();
    await click(buttonIn(nodeOf('Bebidas'), 'Editar'));
    typeName('Bebidas frias');
    await save();
    backend
      .expectOne('/api/v1/categories/2')
      .flush(...problem(409, '/problems/concurrent-modification', 'Versão desatualizada'));
    await settle();
    harness.detectChanges();

    expect(dialog().querySelector('[role="alert"]')?.textContent).toContain(
      'Esta categoria foi alterada por outra pessoa',
    );
    await click(buttonIn(dialog(), 'Recarregar dados atuais'));
    await respondTree([grocery, cleaning, bakery]);
    expect(await closed()).toBe(true);
  });

  it('should explain why a category with active children or products cannot be deactivated', async () => {
    await open();

    await click(buttonIn(nodeOf('Mercearia'), 'Desativar'));
    const status = backend.expectOne('/api/v1/categories/1/status');
    expect(status.request.body).toEqual({ active: false });
    status.flush(...problem(422, '/problems/business-rule-violation', 'A categoria tem subcategorias ativas'));
    await settle();
    harness.detectChanges();

    expect(element.querySelector('[role="alert"]')?.textContent).toContain('A categoria tem subcategorias ativas');
  });

  it('should activate a category and reload the tree', async () => {
    await open();

    await click(buttonIn(nodeOf('Limpeza'), 'Ativar'));
    const status = backend.expectOne('/api/v1/categories/3/status');
    expect(status.request.body).toEqual({ active: true });
    status.flush({ ...cleaning, active: true, version: 2 });
    await settle();

    await respondTree([grocery, { ...cleaning, active: true }, bakery]);
    expect(nodeOf('Limpeza').textContent).toContain('Ativa');
  });
});
