import { Component, computed, inject, signal } from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';
import { MatButtonModule } from '@angular/material/button';
import { MatDialog } from '@angular/material/dialog';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { MatTreeModule } from '@angular/material/tree';
import { problemOf } from '../core/http/problem';
import { CatalogApi, Category } from './catalog-api';
import { CategoryDialog, CategoryDialogData, CategoryDialogResult } from './category-dialog';

@Component({
  selector: 'app-category-tree',
  imports: [MatButtonModule, MatProgressBarModule, MatTreeModule],
  templateUrl: './category-tree.html',
  styleUrl: './category-tree.scss',
})
export class CategoryTree {
  private readonly api = inject(CatalogApi);
  private readonly dialog = inject(MatDialog);

  protected readonly tree = rxResource({ stream: () => this.api.listCategoryTree() });
  protected readonly roots = computed(() => (this.tree.hasValue() ? this.tree.value() : []));
  protected readonly failure = computed(() => {
    const error = this.tree.error();
    return error ? problemOf(error).detail : null;
  });
  protected readonly statusFailure = signal<string | null>(null);
  protected readonly changing = signal<number | null>(null);

  protected readonly childrenOf = (category: Category): Category[] => category.children ?? [];

  protected isRoot(category: Category): boolean {
    return category.parentId === null;
  }

  protected create(parentId: number | null = null): void {
    this.openDialog({ category: null, parentId, roots: this.roots() });
  }

  protected edit(category: Category): void {
    this.openDialog({ category, parentId: null, roots: this.roots() });
  }

  protected toggleStatus(category: Category): void {
    this.statusFailure.set(null);
    this.changing.set(category.id);
    this.api.changeCategoryStatus(category.id, !category.active).subscribe({
      next: () => {
        this.changing.set(null);
        this.tree.reload();
      },
      error: (error: unknown) => {
        this.changing.set(null);
        this.statusFailure.set(problemOf(error).detail);
      },
    });
  }

  private openDialog(data: CategoryDialogData): void {
    this.statusFailure.set(null);
    this.dialog
      .open<CategoryDialog, CategoryDialogData, CategoryDialogResult>(CategoryDialog, { data })
      // sem esperar a animação de saída: a árvore já recarrega enquanto o diálogo some
      .beforeClosed()
      .subscribe((result) => {
        if (result) {
          this.tree.reload();
        }
      });
  }
}
