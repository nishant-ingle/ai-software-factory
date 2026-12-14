import { mkdir, writeFile } from 'node:fs/promises';
import { join } from 'node:path';

const breedNames = [
  'Abyssinian', 'American Bobtail', 'American Curl', 'American Shorthair', 'American Wirehair',
  'Balinese', 'Bengal', 'Birman', 'Bombay', 'British Shorthair', 'Burmese', 'Burmilla',
  'Chartreux', 'Cornish Rex', 'Cymric', 'Devon Rex', 'Egyptian Mau', 'Exotic Shorthair',
  'Havana Brown', 'Himalayan', 'Japanese Bobtail', 'Korat', 'LaPerm', 'Maine Coon', 'Manx',
  'Munchkin', 'Nebelung', 'Norwegian Forest', 'Ocicat', 'Oriental Shorthair', 'Persian',
  'Peterbald', 'Pixiebob', 'Ragamuffin', 'Ragdoll', 'Russian Blue', 'Savannah', 'Scottish Fold',
  'Selkirk Rex', 'Siamese', 'Siberian', 'Singapura', 'Snowshoe', 'Somali', 'Sphynx', 'Tonkinese',
  'Turkish Angora', 'Turkish Van', 'Toyger', 'Scottish Straight',
];

const highlightedBreeds = {
  'Maine Coon': {
    behavior: 'Affectionate, gentle, playful and sociable with the family.',
    nature: 'Friendly family companion with a calm, gentle nature.',
    speciality: 'Fluffy long coat, tufted ears and a big friendly presence.',
  },
  'Norwegian Forest': {
    behavior: 'Gentle and affectionate; enjoys calm time near family.',
    nature: 'Friendly, patient family companion with a soft temperament.',
    speciality: 'Fluffy double coat built for cold forests and cozy homes.',
  },
  Siberian: {
    behavior: 'Affectionate, gentle, playful and people oriented.',
    nature: 'Friendly family companion that enjoys being close to people.',
    speciality: 'Fluffy triple-layer coat and an adventurous, gentle spirit.',
  },
};

function placeholderPhoto(index) {
  const colors = ['#c79b6b', '#a7b27c', '#9c819f', '#d28c72', '#718f9c'];
  const color = colors[index % colors.length];
  const svg = `<svg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 32 32'><path fill='${color}' d='M4 13 3 2l10 7h6l10-7-1 11a11 11 0 1 1-24 0'/></svg>`;
  return `data:image/svg+xml,${encodeURIComponent(svg)}`;
}

export function createManupediaCatalog() {
  return breedNames.map((name, index) => {
    const details = highlightedBreeds[name] || {};
    return {
      name,
      photo: placeholderPhoto(index),
      behavior: details.behavior || 'Curious, alert and observant in a familiar home.',
      habitat: index % 2 === 0 ? 'Comfortable indoors with places to climb and rest.' : 'Enjoys a calm home with room to explore.',
      diet: 'Balanced complete cat food with fresh water.',
      nature: details.nature || 'Independent, clever and quietly affectionate.',
      size: index % 3 === 0 ? 'Medium' : index % 3 === 1 ? 'Small to medium' : 'Medium to large',
      speciality: details.speciality || 'Distinctive coat and a curious personality.',
    };
  });
}
export async function writeManupediaCatalogMigration(projectRoot, catalog) {
  const migration = join(projectRoot, 'backend/src/main/resources/db/migration/V2__seed_manupedia_catalog.sql');
  await mkdir(join(projectRoot, 'backend/src/main/resources/db/migration'), { recursive: true });
  const rows = catalog.map((breed) => `INSERT INTO app_cat_breed (name, photo, behavior, habitat, diet, nature, size, speciality) VALUES (${[
    breed.name, breed.photo, breed.behavior, breed.habitat, breed.diet, breed.nature, breed.size, breed.speciality,
  ].map(sqlString).join(', ')});`);
  await writeFile(migration, `-- Preloaded local catalog for the ManuPedia E2E project.\n${rows.join('\n')}\n`, 'utf8');
}

function sqlString(value) {
  return `'${String(value).replaceAll("'", "''")}'`;
}
