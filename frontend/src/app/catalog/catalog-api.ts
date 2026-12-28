import { HttpClient } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable } from 'rxjs';
import { UnitOfMeasure } from '../core/format/labels';
import { Page } from '../core/http/page';
import { toParams } from '../core/http/params';

const PRODUCTS_URL = '/api/v1/products';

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
  active?: boolean;
  page?: number;
  size?: number;
}

@Injectable({ providedIn: 'root' })
export class CatalogApi {
  private readonly http = inject(HttpClient);

  searchProducts(search: ProductSearch): Observable<Page<Product>> {
    return this.http.get<Page<Product>>(PRODUCTS_URL, { params: toParams({ ...search }) });
  }

  getProduct(id: number): Observable<Product> {
    return this.http.get<Product>(`${PRODUCTS_URL}/${id}`);
  }
}
