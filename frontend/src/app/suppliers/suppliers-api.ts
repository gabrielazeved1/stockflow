import { HttpClient } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable } from 'rxjs';
import { Page } from '../core/http/page';
import { toParams } from '../core/http/params';

const SUPPLIERS_URL = '/api/v1/suppliers';

export interface Address {
  street: string | null;
  number: string | null;
  complement: string | null;
  district: string | null;
  city: string | null;
  state: string | null;
  zipCode: string | null;
}

export interface Supplier {
  id: number;
  legalName: string;
  contactName: string | null;
  cnpj: string | null;
  email: string | null;
  phone: string | null;
  address: Address | null;
  active: boolean;
  version: number;
}

export interface SupplierSearch {
  q?: string;
  active?: boolean | null;
  page?: number;
  size?: number;
}

export interface SupplierBody {
  legalName: string;
  contactName: string | null;
  cnpj: string | null;
  email: string | null;
  phone: string | null;
  address: Address | null;
}

export interface SupplierUpdate extends SupplierBody {
  version: number;
}

@Injectable({ providedIn: 'root' })
export class SuppliersApi {
  private readonly http = inject(HttpClient);

  listSuppliers(search: SupplierSearch): Observable<Page<Supplier>> {
    return this.http.get<Page<Supplier>>(SUPPLIERS_URL, { params: toParams({ ...search }) });
  }

  getSupplier(id: number): Observable<Supplier> {
    return this.http.get<Supplier>(`${SUPPLIERS_URL}/${id}`);
  }

  createSupplier(body: SupplierBody): Observable<Supplier> {
    return this.http.post<Supplier>(SUPPLIERS_URL, body);
  }

  updateSupplier(id: number, body: SupplierUpdate): Observable<Supplier> {
    return this.http.put<Supplier>(`${SUPPLIERS_URL}/${id}`, body);
  }

  changeSupplierStatus(id: number, active: boolean): Observable<Supplier> {
    return this.http.patch<Supplier>(`${SUPPLIERS_URL}/${id}/status`, { active });
  }
}
