# GitHub settings prepared for the first release

These files are local preparation. Committing them doesn't configure GitHub. Apply them
with `gh` from the repository root, using an account that administers
`kareem2099/DotGhostBoard-Android`.

| File | Intended configuration |
| --- | --- |
| `about.json` | Repository description and DotSuite homepage |
| `topics.json` | Complete topic list. Applying it replaces the existing topics. |

```sh
gh repo edit kareem2099/DotGhostBoard-Android \
  --description "$(jq -r .description .github/repository-settings/about.json)" \
  --homepage "$(jq -r .homepage .github/repository-settings/about.json)"
```

```sh
jq '{names}' .github/repository-settings/topics.json \
  | gh api -X PUT repos/kareem2099/DotGhostBoard-Android/topics --input -
```
