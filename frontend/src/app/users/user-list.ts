import { Component, computed, inject, signal } from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';
import { MatButtonModule } from '@angular/material/button';
import { MatPaginatorModule, PageEvent } from '@angular/material/paginator';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { MatTableModule } from '@angular/material/table';
import { RouterLink } from '@angular/router';
import { Session } from '../core/auth/session';
import { roleLabels } from '../core/format/labels';
import { problemOf } from '../core/http/problem';
import { listQuery } from '../core/list/list-query';
import { User, UsersApi } from './users-api';

const PAGE_SIZE = 20;

@Component({
  selector: 'app-user-list',
  imports: [MatButtonModule, MatPaginatorModule, MatProgressBarModule, MatTableModule, RouterLink],
  templateUrl: './user-list.html',
  styleUrl: './user-list.scss',
})
export class UserList {
  private readonly api = inject(UsersApi);
  private readonly session = inject(Session);
  private readonly query = listQuery();

  protected readonly columns = ['name', 'email', 'role', 'status', 'actions'];
  protected readonly pageSize = PAGE_SIZE;
  protected readonly pageIndex = this.query.pageIndex;

  protected readonly users = rxResource({
    params: () => ({ page: this.pageIndex(), size: PAGE_SIZE }),
    stream: ({ params }) => this.api.listUsers(params),
  });
  protected readonly failure = computed(() => {
    const error = this.users.error();
    return error ? problemOf(error).detail : null;
  });
  protected readonly statusFailure = signal<string | null>(null);
  protected readonly changing = signal<number | null>(null);

  // o servidor recusa desativar a própria conta, então a ação nem aparece
  protected isMe(user: User): boolean {
    return user.id === this.session.user()?.id;
  }

  protected roleOf(user: User): string {
    return roleLabels[user.role];
  }

  protected changePage(event: PageEvent): void {
    this.query.goToPage(event.pageIndex);
  }

  protected toggleStatus(user: User): void {
    this.statusFailure.set(null);
    this.changing.set(user.id);
    this.api.changeUserStatus(user.id, !user.active).subscribe({
      next: () => {
        this.changing.set(null);
        this.users.reload();
      },
      error: (error: unknown) => {
        this.changing.set(null);
        this.statusFailure.set(problemOf(error).detail);
      },
    });
  }
}
