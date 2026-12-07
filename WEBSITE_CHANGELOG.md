# Head Up website updates

## 2026-12-08 — Pages publication retry fix

- The first deployment could not find the newly uploaded artifact; a retry then found two artifacts with the same name.
- Give each workflow run/attempt its own artifact name and use that exact name for deployment. Allow 10 seconds for GitHub artifact indexing after upload.
- Keep the existing deployment branch, permissions, and website content unchanged.

## 2026-12-08 — Angle Zero branding and page cleanup

- Replace the navigation arrow icon with the supplied transparent Angle Zero logo. The original PNG is preserved; the SVG viewport excludes its empty margins.
- Remove the two hero buttons: Internal testing only / 目前僅開放內測 and View GitHub Project / 查看 GitHub 專案.
- Remove the footer containing Head Up Demo MVP and the technology credits, including their unused styles and translations.
- Preserve the Head Up name, language selector, page sections, screenshots, and separate Pilot Status panel. Android source and APKs are unchanged.
- Validation: JavaScript syntax, local asset paths, and diff checks passed. Chrome preview confirmed the logo, removed hero buttons/footer, working Traditional Chinese/English switching, retained Pilot Status panel, and no horizontal overflow at the desktop viewport.
- Publication: this commit is intended for codex/headup-version-control, which automatically deploys docs/ to GitHub Pages.
