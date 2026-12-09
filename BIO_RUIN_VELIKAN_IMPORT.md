# BioRuin 3D — integrar o modelo Velikan

O modelo 3D Velikan deve ficar na raiz do repositório como `velikan.glb`. O arquivo GLB inclui a malha, materiais e texturas. Não é apenas uma textura para as meshes OBJ existentes.

## Instruções
1. Verifique se `velikan.glb` está na raiz do repositório. Se ainda não estiver, peça para adicioná-lo antes de tentar integrar.
2. Leia `PROMPT_AI_STUDIO_VELIKAN.txt` e siga as instruções para integrar o modelo como novo visual do personagem principal.
3. Preserve o motor OpenGL ES 3.0 atual, gameplay, hitbox, colisões, câmera, controles, armas, salvamento e workflow de build.
4. Não converta o GLB em OBJ nem descarte os materiais/texturas.
5. Faça as alterações mínimas, compile e reporte exatamente o que foi testado.

Atenção: o arquivo GLB é grande (aprox. 36.9 MB). O pacote de asset fornecido deve ser extraído e o `velikan.glb` enviado à raiz deste repositório.