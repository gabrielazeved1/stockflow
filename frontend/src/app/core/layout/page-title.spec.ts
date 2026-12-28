import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Title } from '@angular/platform-browser';
import { provideRouter, TitleStrategy } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { PageTitle } from './page-title';

@Component({ template: '' })
class Blank {}

describe('PageTitle', () => {
  let harness: RouterTestingHarness;
  let title: Title;

  beforeEach(async () => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([
          { path: 'estoque', component: Blank, title: 'Estoque' },
          { path: 'sem-titulo', component: Blank },
        ]),
        { provide: TitleStrategy, useClass: PageTitle },
      ],
    });
    harness = await RouterTestingHarness.create();
    title = TestBed.inject(Title);
  });

  it('should name the screen before the application in the browser tab', async () => {
    await harness.navigateByUrl('/estoque');

    expect(title.getTitle()).toBe('Estoque · StockFlow');
  });

  it('should fall back to the application name when the screen has no title', async () => {
    await harness.navigateByUrl('/sem-titulo');

    expect(title.getTitle()).toBe('StockFlow');
  });
});
