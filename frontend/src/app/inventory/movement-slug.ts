import { MovementType } from '../core/format/labels';

// o tipo vai em português no endereço, porque o usuário o vê
const slugs: Record<MovementType, string> = {
  INBOUND: 'entrada',
  OUTBOUND: 'saida',
  ADJUSTMENT: 'ajuste',
};

export function slugOf(type: MovementType): string {
  return slugs[type];
}

export function typeOfSlug(slug: string | null): MovementType | null {
  const entry = Object.entries(slugs).find(([, value]) => value === slug);
  return entry ? (entry[0] as MovementType) : null;
}
