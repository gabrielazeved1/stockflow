import { toParams } from './params';

describe('toParams', () => {
  it('should leave out empty values so the server applies its default', () => {
    const params = toParams({ q: '', categoryId: null, active: undefined, page: 0 });

    expect(params.keys()).toEqual(['page']);
    expect(params.get('page')).toBe('0');
  });

  it('should send false, because it filters as much as true', () => {
    const params = toParams({ active: false, belowMinimum: true });

    expect(params.get('active')).toBe('false');
    expect(params.get('belowMinimum')).toBe('true');
  });
});
