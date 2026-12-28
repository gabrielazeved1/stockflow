import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { ListQuery, listQuery } from './list-query';

@Component({ template: '' })
class Screen {
  readonly query: ListQuery = listQuery();
}

function settle(): Promise<void> {
  return new Promise((resolve) => setTimeout(resolve));
}

describe('listQuery', () => {
  let harness: RouterTestingHarness;
  let router: Router;

  async function open(url: string): Promise<ListQuery> {
    const screen = await harness.navigateByUrl(url, Screen);
    return screen.query;
  }

  beforeEach(async () => {
    TestBed.configureTestingModule({ providers: [provideRouter([{ path: 'lista', component: Screen }])] });
    harness = await RouterTestingHarness.create();
    router = TestBed.inject(Router);
  });

  it('should read the filters and the page from the address, the page counting from 1', async () => {
    const query = await open('/lista?q=caf%C3%A9&pagina=3');

    expect(query.text('q')()).toBe('café');
    expect(query.text('outro')()).toBe('');
    expect(query.pageIndex()).toBe(2);
  });

  it.each(['', '?pagina=0', '?pagina=abc', '?pagina=-2'])('should start at the first page with %j', async (search) => {
    const query = await open(`/lista${search}`);

    expect(query.pageIndex()).toBe(0);
  });

  it('should change a filter and go back to the first page, dropping empty values', async () => {
    const query = await open('/lista?q=caf&baixo=1&pagina=4');

    query.filter({ q: 'água', baixo: null });
    await settle();

    expect(router.url).toBe('/lista?q=%C3%A1gua');
  });

  it('should change the page keeping the filters, without a page number for the first one', async () => {
    const query = await open('/lista?q=caf');

    query.goToPage(1);
    await settle();
    expect(router.url).toBe('/lista?q=caf&pagina=2');

    query.goToPage(0);
    await settle();
    expect(router.url).toBe('/lista?q=caf');
  });

  it('should follow the address when it changes', async () => {
    const query = await open('/lista?q=caf');

    await harness.navigateByUrl('/lista?q=arroz&pagina=2');

    expect(query.text('q')()).toBe('arroz');
    expect(query.pageIndex()).toBe(1);
  });
});
