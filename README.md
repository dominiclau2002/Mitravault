[![Review Assignment Due Date](https://classroom.github.com/assets/deadline-readme-button-22041afd0340ce965d47ae6ef1cefeee28c7c493a6346c4f15d667ab976d596c.svg)](https://classroom.github.com/a/ojTTbieH)

## Security automation

This repository now includes:
- Dependabot updates: [`.github/dependabot.yml`](.github/dependabot.yml)
- CodeQL analysis workflow: [`.github/workflows/codeql-security-analysis.yml`](.github/workflows/codeql-security-analysis.yml)
- Container scan workflow: [`.github/workflows/client-service-container-scan.yml`](.github/workflows/client-service-container-scan.yml)
- CI/CD workflow: [`.github/workflows/client-service-ci-cd.yml`](.github/workflows/client-service-ci-cd.yml)

## GitHub settings to enable manually

These must be turned on in repository settings:
1. `Settings -> Actions -> General`
   - Allow GitHub Actions
   - Set workflow permissions to `Read and write permissions` (needed for image publish)
2. `Security -> Code security and analysis`
   - Enable Dependabot alerts
   - Enable Dependabot security updates
   - Enable secret scanning and push protection (if available for your plan/classroom org)
3. `Settings -> Branches`
   - Add branch protection for `main` and require passing checks before merge
