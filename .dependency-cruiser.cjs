module.exports = {
  forbidden: [
    {
      name: 'no-application-cycles',
      severity: 'error',
      from: { path: '^(app|lib)/' },
      to: { circular: true }
    },
    {
      name: 'server-libraries-do-not-depend-on-presentation',
      severity: 'error',
      from: { path: '^lib/' },
      to: { path: '^app/' }
    },
    {
      name: 'presentation-uses-services',
      severity: 'error',
      from: { path: '^app/', pathNot: '^app/api/health/route\\.js$' },
      to: { path: '^lib/(db|[^/]+/repository)\\.js$' }
    }
  ],
  options: { doNotFollow: { path: 'node_modules' } }
}
