import { Component, inject, signal } from '@angular/core';
import { FormControl, FormGroup, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MAT_DIALOG_DATA, MatDialogModule, MatDialogRef } from '@angular/material/dialog';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { MatSelectModule } from '@angular/material/select';
import { Observable } from 'rxjs';
import { applyServerErrors, isConcurrentModification, problemOf } from '../core/http/problem';
import { CatalogApi, Category } from './catalog-api';

const NAME_MAX = 120;
const NOT_BLANK = /\S/;

export interface CategoryDialogData {
  // ausente na criação
  category: Category | null;
  // pai já escolhido quando a criação parte da linha de uma raiz
  parentId: number | null;
  roots: Category[];
}

// saved: gravou; reload: a pessoa pediu os dados atuais depois de um conflito de versão
export type CategoryDialogResult = 'saved' | 'reload';

@Component({
  selector: 'app-category-dialog',
  imports: [MatButtonModule, MatDialogModule, MatFormFieldModule, MatInputModule, MatSelectModule, ReactiveFormsModule],
  templateUrl: './category-dialog.html',
  styleUrl: './category-dialog.scss',
})
export class CategoryDialog {
  private readonly api = inject(CatalogApi);
  private readonly dialogRef = inject<MatDialogRef<CategoryDialog, CategoryDialogResult>>(MatDialogRef);
  private readonly data = inject<CategoryDialogData>(MAT_DIALOG_DATA);

  protected readonly title = this.data.category
    ? 'Editar categoria'
    : this.data.parentId !== null
      ? 'Nova subcategoria'
      : 'Nova categoria';
  // rn19: a árvore tem dois níveis, então quem tem filhas fica na raiz
  protected readonly hasChildren = (this.data.category?.children?.length ?? 0) > 0;
  // só raízes viram pai, o que já impede um terceiro nível; o pai atual fica mesmo inativo
  protected readonly parents = this.data.roots.filter(
    (root) =>
      root.id !== this.data.category?.id && (root.active || root.id === this.data.category?.parentId),
  );
  protected readonly form = new FormGroup({
    name: new FormControl(this.data.category?.name ?? '', {
      nonNullable: true,
      validators: [Validators.required, Validators.pattern(NOT_BLANK), Validators.maxLength(NAME_MAX)],
    }),
    parent: new FormControl<number | null>(this.data.category?.parentId ?? this.data.parentId),
  });
  protected readonly sending = signal(false);
  protected readonly conflict = signal(false);
  protected readonly failure = signal<string[]>([]);

  protected submit(): void {
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }
    this.sending.set(true);
    this.failure.set([]);
    this.save().subscribe({
      next: () => this.dialogRef.close('saved'),
      error: (error: unknown) => this.fail(error),
    });
  }

  protected reload(): void {
    this.dialogRef.close('reload');
  }

  private save(): Observable<Category> {
    const body = {
      name: this.form.controls.name.value.trim(),
      parentId: this.hasChildren ? null : this.form.controls.parent.value,
    };
    const category = this.data.category;
    return category
      ? this.api.updateCategory(category.id, { ...body, version: category.version })
      : this.api.createCategory(body);
  }

  private fail(error: unknown): void {
    this.sending.set(false);
    const problem = problemOf(error);
    if (isConcurrentModification(problem)) {
      this.conflict.set(true);
      return;
    }
    if (problem.type === '/problems/duplicate-resource') {
      this.form.controls.name.setErrors({ server: 'Já existe uma categoria com esse nome neste nível' });
      this.form.controls.name.markAsTouched();
      return;
    }
    const unmatched = applyServerErrors(this.form, {
      ...problem,
      errors: problem.errors.map((item) => ({ ...item, field: item.field === 'parentId' ? 'parent' : item.field })),
    });
    this.failure.set(problem.status === 400 && unmatched.length === 0 ? [] : [problem.detail, ...unmatched]);
  }
}
