# Directorio de secretos (`tmp-pfinal-music-ai`)

Este directorio almacena únicamente los archivos privados fuera del repositorio y fuera de la imagen Docker:

- `openrouter_api_key`: llave de API de OpenRouter (`sk-or-v1-...`).
- `app_token`: token aleatorio compartido entre la app Android y el servicio `/v1/dj`.

## Seguridad y montaje

- El repositorio y la imagen Docker excluyen todo bajo `secrets/` (vía `.gitignore` y `.dockerignore`) excepto este `README.md`.
- En el servidor, la carpeta `~/tmp-pfinal-music-ai/secrets/` usa permisos `chmod 700` y ambos archivos usan `chmod 600` (propiedad del usuario del servicio, `uid=1000`, legible en modo solo lectura `/run/secrets:ro` por `appuser` dentro del contenedor).

## Cómo cargar o actualizar tu llave de OpenRouter en el servidor

1. Opción recomendada directa en el servidor (la llave nunca toca tu PC ni archivos temporales; `-t` asigna la terminal interactiva para `nano`):
   ```bash
   ssh -t tu-servidor "nano ~/tmp-pfinal-music-ai/secrets/openrouter_api_key"
   ```
   Pega tu llave `sk-or-v1-...` en una línea nueva debajo de los comentarios y guarda. No necesitas reconstruir ni reiniciar el contenedor (`load_settings()` lee `/run/secrets/openrouter_api_key` por petición).

2. Opción local: pega la llave en `backend/tmp-pfinal-music-ai/secrets/openrouter_api_key` (ignorado por Git) y sincronízala por `scp`:
   ```bash
   scp backend/tmp-pfinal-music-ai/secrets/openrouter_api_key tu-servidor:~/tmp-pfinal-music-ai/secrets/openrouter_api_key
   ```
