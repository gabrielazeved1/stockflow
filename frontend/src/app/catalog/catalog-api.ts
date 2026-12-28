import { HttpClient } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { EMPTY, expand, Observable, reduce } from 'rxjs';
import { UnitOfMeasure } from '../core/format/labels';
import { Page } from '../core/http/page';
import { toParams } from '../core/http/params';

const PRODUCTS_URL = '/api/v1/products';
const CATEGORIES_URL = '/api/v1/categories';
// o máximo que a api aceita por página
const CATEGORY_PAGE_SIZE = 100;

export interface Product {
  id: number;
  sku: string;
  name: string;
  unit: UnitOfMeasure;
  minQuantity: number;
  description: string | null;
  categoryId: number | null;
  costPrice: number | null;
  salePrice: number | null;
  active: boolean;
  version: number;
}

export interface ProductSearch {
  q?: string;
  categoryId?: number | null;
  active?: boolean | null;
  page?: number;
  size?: number;
}

export interface ProductCreate {
  sku: string;
  name: string;
  unit: UnitOfMeasure;
  minQuantity: number;
  description: string | null;
  categoryId: number | null;
  costPrice: number | null;
  salePrice: number | null;
}

// sku e unidade não mudam depois de criados: o put não os aceita
export interface ProductUpdate {
  name: string;
  description: string | null;
  categoryId: number | null;
  costPrice: number | null;
  salePrice: number | null;
  minQuantity: number;
  version: number;
}

export interface Category {
  id: number;
  name: string;
  parentId: number | null;
  active: boolean;
  version: number;
  // a lista traz as raízes, cada uma com as suas subcategorias
  children: Category[] | null;
}

export interface CategorySearch {
  active?: boolean | null;
  page?: number;
  size?: number;
}

export interface CategoryCreate {
  name: string;
  parentId: number | null;
}

export interface CategoryUpdate extends CategoryCreate {
  version: number;
}

@Injectable({ providedIn: 'root' })
export class CatalogApi {
  private readonly http = inject(HttpClient);

  listProducts(search: ProductSearch): Observable<Page<Product>> {
    return this.http.get<Page<Product>>(PRODUCTS_URL, { params: toParams({ ...search }) });
  }

  getProduct(id: number): Observable<Product> {
    return this.http.get<Product>(`${PRODUCTS_URL}/${id}`);
  }

  createProduct(body: ProductCreate): Observable<Product> {
    return this.http.post<Product>(PRODUCTS_URL, body);
  }

  updateProduct(id: number, body: ProductUpdate): Observable<Product> {
    return this.http.put<Product>(`${PRODUCTS_URL}/${id}`, body);
  }

  changeProductStatus(id: number, active: boolean): Observable<Product> {
    return this.http.patch<Product>(`${PRODUCTS_URL}/${id}/status`, { active });
  }

  listCategories(search: CategorySearch): Observable<Page<Category>> {
    return this.http.get<Page<Category>>(CATEGORIES_URL, { params: toParams({ ...search }) });
  }

  // a árvore inteira cabe em poucas páginas, e as telas precisam dela toda para filtrar e escolher o pai
  listCategoryTree(): Observable<Category[]> {
    const pageOf = (page: number) => this.listCategories({ page, size: CATEGORY_PAGE_SIZE });
    return pageOf(0).pipe(
      expand((current) => (current.page + 1 < current.totalPages ? pageOf(current.page + 1) : EMPTY)),
      reduce((roots: Category[], current) => [...roots, ...current.content], []),
    );
  }

  createCategory(body: CategoryCreate): Observable<Category> {
    return this.http.post<Category>(CATEGORIES_URL, body);
  }

  updateCategory(id: number, body: CategoryUpdate): Observable<Category> {
    return this.http.put<Category>(`${CATEGORIES_URL}/${id}`, body);
  }

  changeCategoryStatus(id: number, active: boolean): Observable<Category> {
    return this.http.patch<Category>(`${CATEGORIES_URL}/${id}/status`, { active });
  }
}
