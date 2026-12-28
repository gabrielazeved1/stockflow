import { Route, Routes } from '@angular/router';
import { Role } from '../format/labels';

export interface MenuEntry {
  label: string;
  order: number;
}

export interface ScreenData {
  roles?: Role[];
  menu?: MenuEntry;
}

export interface Screen {
  url: string;
  roles: Role[];
  menu?: MenuEntry;
}

// junta os caminhos das rotas aninhadas e devolve só as que declaram perfis em data.roles
export function screensOf(routes: Routes, parentUrl = ''): Screen[] {
  return routes.flatMap((route) => {
    const url = joinUrl(parentUrl, route.path ?? '');
    const data = route.data as ScreenData | undefined;
    const own: Screen[] = data?.roles ? [{ url, roles: data.roles, menu: data.menu }] : [];
    return [...own, ...screensOf(childrenOf(route), url)];
  });
}

export function canOpen(screen: Screen, role: Role): boolean {
  return screen.roles.includes(role);
}

function childrenOf(route: Route): Routes {
  return route.children ?? [];
}

function joinUrl(parent: string, path: string): string {
  if (!path) {
    return parent || '/';
  }
  return `${parent === '/' ? '' : parent}/${path}`;
}
