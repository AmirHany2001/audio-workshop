/** The structure rules of the frontend, checked on every build (the same idea as ArchitectureTest in the backend). */
module.exports = {
  forbidden: [
    {
      name: 'no-circular',
      comment: 'Two files that import each other make the code hard to follow and to test.',
      severity: 'error',
      from: {},
      to: { circular: true },
    },
    {
      name: 'feature-does-not-import-another-feature',
      comment: 'A feature may use shared/ only. If two features need the same thing, it moves to shared/.',
      severity: 'error',
      from: { path: '^src/features/([^/]+)/' },
      to: { path: '^src/features/([^/]+)/', pathNot: '^src/features/$1/' },
    },
    {
      name: 'shared-does-not-import-features-or-app',
      comment: 'shared/ is below the features: it must not know them.',
      severity: 'error',
      from: { path: '^src/shared/' },
      to: { path: '^src/(features|app)/' },
    },
    {
      name: 'features-do-not-import-app',
      comment: 'The app wires the features together, never the other way round.',
      severity: 'error',
      from: { path: '^src/features/' },
      to: { path: '^src/app/' },
    },
  ],
  options: {
    doNotFollow: { path: 'node_modules' },
    parser: 'swc',
    exclude: { path: '\\.test\\.(ts|tsx)$|^src/test/' },
  },
}
