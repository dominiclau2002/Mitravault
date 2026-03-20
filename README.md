[![Review Assignment Due Date](https://classroom.github.com/assets/deadline-readme-button-22041afd0340ce965d47ae6ef1cefeee28c7c493a6346c4f15d667ab976d596c.svg)](https://classroom.github.com/a/ojTTbieH)


## Pull private GHCR image
In the CD step for client service, the latest image of client service is pushed into the Github Container Repository. The docker compose has been modified to pull from this image instead of building to avoid the long build time of the client service (>10 mins)

The package is private, Docker must authenticate to GitHub Container Registry (`ghcr.io`) before pull.

1. Create a Personal Access Token (PAT) in GitHub.
   - Github webpage -> Settings -> Developer settings -> Personal access tokens -> Tokens (classic) -> Generate new token -> (classic)
   - Minimum scope for pull: `read:packages`
   - If using a fine-grained token, grant package read access for this repository/org package.
   - the token secret is `YOUR_PAT` in step 2.
2. Login to GHCR from your terminal:

```bash
echo <YOUR_PAT> | docker login ghcr.io -u <YOUR_GITHUB_USERNAME> --password-stdin
```

3. Optional logout after use. If you do logout, everytime u run docker compose need to login again:

```bash
docker logout ghcr.io
```
