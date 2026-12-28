import { Category } from './catalog-api';

export interface CategoryOption {
  id: number;
  label: string;
}

// lista plana para escolher: cada raiz seguida das suas subcategorias, que levam o nome da raiz
// com onlyActive fica de fora a categoria inativa e tudo abaixo dela, porque não recebe produtos (rn18)
export function categoryOptions(roots: Category[], { onlyActive }: { onlyActive: boolean }): CategoryOption[] {
  const usable = (category: Category) => !onlyActive || category.active;
  return roots.filter(usable).flatMap((root) => [
    { id: root.id, label: root.name },
    ...(root.children ?? []).filter(usable).map((child) => ({ id: child.id, label: `${root.name} › ${child.name}` })),
  ]);
}
