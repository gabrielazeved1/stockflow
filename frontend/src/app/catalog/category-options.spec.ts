import { Category } from './catalog-api';
import { categoryOptions } from './category-options';

const drinks: Category = { id: 2, name: 'Bebidas', parentId: 1, active: true, version: 0, children: null };
const candy: Category = { id: 4, name: 'Doces', parentId: 1, active: false, version: 0, children: null };
const soap: Category = { id: 5, name: 'Sabão', parentId: 3, active: true, version: 0, children: null };
const grocery: Category = { id: 1, name: 'Mercearia', parentId: null, active: true, version: 0, children: [drinks, candy] };
const cleaning: Category = { id: 3, name: 'Limpeza', parentId: null, active: false, version: 0, children: [soap] };

describe('categoryOptions', () => {
  it('should list each root followed by its subcategories named after the root', () => {
    expect(categoryOptions([grocery, cleaning], { onlyActive: false })).toEqual([
      { id: 1, label: 'Mercearia' },
      { id: 2, label: 'Mercearia › Bebidas' },
      { id: 4, label: 'Mercearia › Doces' },
      { id: 3, label: 'Limpeza' },
      { id: 5, label: 'Limpeza › Sabão' },
    ]);
  });

  it('should leave out inactive categories and whatever is below them when only active ones count', () => {
    expect(categoryOptions([grocery, cleaning], { onlyActive: true })).toEqual([
      { id: 1, label: 'Mercearia' },
      { id: 2, label: 'Mercearia › Bebidas' },
    ]);
  });
});
