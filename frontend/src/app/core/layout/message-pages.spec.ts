import { Component, Type } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { Session } from '../auth/session';
import { Forbidden } from './forbidden';
import { NotFound } from './not-found';

@Component({ template: '' })
class Blank {}

describe('message pages', () => {
  function render(page: Type<unknown>): HTMLElement {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([
          {
            path: '',
            children: [{ path: 'estoque', component: Blank, data: { roles: ['OPERATOR'] } }],
          },
        ]),
      ],
    });
    TestBed.inject(Session).signIn('token', {
      id: 1,
      name: 'Ana',
      email: 'ana@stockflow.example',
      role: 'OPERATOR',
      active: true,
      createdAt: '',
    });
    const fixture = TestBed.createComponent(page);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('should tell that the role cannot open the screen, linking to the home screen', () => {
    const element = render(Forbidden);

    expect(element.textContent).toContain('Seu perfil não permite acessar esta tela');
    expect(element.querySelector('a')?.getAttribute('href')).toBe('/estoque');
  });

  it('should tell that the page does not exist, linking to the home screen', () => {
    const element = render(NotFound);

    expect(element.textContent).toContain('Página não encontrada');
    expect(element.querySelector('a')?.getAttribute('href')).toBe('/estoque');
  });
});
