package com.example.engine

/**
 * Feed HTML offline para testar imediatamente o motor JS real (MutationObserver + 3 regras)
 * dentro da WebView sem exigir login em redes sociais.
 */
object AntiAiSimulatorHtml {

    fun buildHtml(): String = """
        <!DOCTYPE html>
        <html lang="pt-BR">
        <head>
          <meta charset="UTF-8" />
          <meta name="viewport" content="width=device-width, initial-scale=1.0" />
          <meta name="theme-color" content="#0B0F14" />
          <title>Simulador Escudo Anti-IA</title>
          <style>
            * { box-sizing: border-box; margin: 0; padding: 0; }
            body {
              background: #0B0F14;
              color: #F1F5F9;
              font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif;
              padding: 14px 12px 110px 12px;
            }
            .banner {
              background: #131A23;
              border: 1px solid #263345;
              border-radius: 16px;
              padding: 14px 16px;
              margin-bottom: 14px;
            }
            .banner h1 { font-size: 16px; margin-bottom: 4px; color: #F1F5F9; }
            .banner p { font-size: 12px; color: #94A3B8; line-height: 1.45; }
            article {
              background: #131A23;
              border: 1px solid #222F40;
              border-radius: 16px;
              padding: 14px;
              margin-bottom: 12px;
            }
            .header {
              display: flex;
              align-items: center;
              justify-content: space-between;
              margin-bottom: 10px;
            }
            .user { display: flex; align-items: center; gap: 10px; }
            .avatar {
              width: 34px;
              height: 34px;
              border-radius: 50%;
              background: #1E2A3A;
              color: #E2E8F0;
              font-weight: 700;
              font-size: 12px;
              display: flex;
              align-items: center;
              justify-content: center;
            }
            .name { font-size: 13px; font-weight: 600; color: #F1F5F9; }
            .handle { font-size: 11px; color: #64748B; }
            .pill {
              font-size: 10px;
              padding: 3px 8px;
              border-radius: 999px;
              background: #1F2B3A;
              color: #94A3B8;
              font-weight: 600;
            }
            .pill.ai {
              background: rgba(245, 158, 11, 0.16);
              color: #FBBF24;
              border: 1px solid rgba(245, 158, 11, 0.3);
            }
            .pill.human {
              background: rgba(16, 185, 129, 0.14);
              color: #34D399;
              border: 1px solid rgba(16, 185, 129, 0.25);
            }
            .body { font-size: 13px; line-height: 1.48; color: #CBD5E1; margin-bottom: 8px; }
            .tags { font-size: 12px; color: #38BDF8; }
            .load-btn {
              width: 100%;
              border: 1px solid rgba(16, 185, 129, 0.45);
              background: rgba(16, 185, 129, 0.12);
              color: #34D399;
              font-size: 13px;
              font-weight: 600;
              padding: 13px 16px;
              border-radius: 14px;
              margin-top: 8px;
              cursor: pointer;
            }
          </style>
        </head>
        <body>
          <div class="banner">
            <h1>Feed de Teste — Motor Anti-IA</h1>
            <p>Esta página local simula posts reais de redes sociais para você validar as 3 regras, o MutationObserver e a troca entre aviso discreto e ocultação total.</p>
          </div>

          <div id="feed">
            <article data-anti-ai-post="true" data-author="ana.fotografia">
              <div class="header">
                <div class="user">
                  <div class="avatar">AF</div>
                  <div>
                    <div class="name">Ana Fotografia</div>
                    <div class="handle">@ana.fotografia • Agora</div>
                  </div>
                </div>
                <span class="pill human">Humano</span>
              </div>
              <p class="body">Café coado na janela antes de sair para fotografar o centro histórico. Luz natural da manhã é insubstituível.</p>
              <div class="tags">#fotografia #cafe #manha</div>
            </article>

            <article data-anti-ai-post="true" data-author="studio.futuro" aria-label="Postagem rotulada: Feito com IA">
              <div class="header">
                <div class="user">
                  <div class="avatar">SF</div>
                  <div>
                    <div class="name">Studio Futuro</div>
                    <div class="handle">@studio.futuro • 4 min</div>
                  </div>
                </div>
                <span class="pill ai">Feito com IA</span>
              </div>
              <p class="body">Cidade flutuante em 2099 com trens magnéticos e nuvens neon hiper-realistas.</p>
              <div class="tags">Informações de IA • Conteúdo alterado ou sintético</div>
            </article>

            <article data-anti-ai-post="true" data-author="midjourney">
              <div class="header">
                <div class="user">
                  <div class="avatar">MJ</div>
                  <div>
                    <div class="name">Midjourney Showcase</div>
                    <div class="handle">@midjourney • 9 min</div>
                  </div>
                </div>
                <span class="pill">Lista Negra</span>
              </div>
              <p class="body">Coleção diária de retratos ultrarrealistas com iluminação de estúdio criada para inspirar sua semana.</p>
              <div class="tags">#conceito #galeria</div>
            </article>

            <article data-anti-ai-post="true" data-author="canal.criativo">
              <div class="header">
                <div class="user">
                  <div class="avatar">CC</div>
                  <div>
                    <div class="name">Canal Criativo</div>
                    <div class="handle">@canal.criativo • 15 min</div>
                  </div>
                </div>
                <span class="pill">Heurística</span>
              </div>
              <p class="body">Você não vai acreditar nesse resultado! Prompt: cinematic cyber owl neon reflections --ar 9:16 ✨🤖⚡🎨</p>
              <div class="tags">#aiart #sora #feitocomia</div>
            </article>

            <article data-anti-ai-post="true" data-author="loja.oferta" data-anti-ai-ad="true">
              <div class="header">
                <div class="user">
                  <div class="avatar">LO</div>
                  <div>
                    <div class="name">Oferta Turbo</div>
                    <div class="handle">Patrocinado</div>
                  </div>
                </div>
                <span class="pill">Patrocinado</span>
              </div>
              <p class="body">Mega promoção imperdível! Compre agora com 70% OFF apenas hoje.</p>
              <div class="tags">Publicidade • Saiba mais</div>
            </article>

            <article data-anti-ai-post="true" data-author="canal.review">
              <div class="header">
                <div class="user">
                  <div class="avatar">CR</div>
                  <div>
                    <div class="name">Review Patrocinado</div>
                    <div class="handle">@canal.review • Inclui promoção paga</div>
                  </div>
                </div>
                <span class="pill">Promoção paga</span>
              </div>
              <p class="body">Testando o produto da marca parceira. Use meu cupom e confira o link de afiliado na bio!</p>
              <div class="tags">#publi #parceriapaga</div>
            </article>

            <article data-anti-ai-post="true" data-author="pedro.dev">
              <div class="header">
                <div class="user">
                  <div class="avatar">PD</div>
                  <div>
                    <div class="name">Pedro Martins</div>
                    <div class="handle">@pedro.dev • 28 min</div>
                  </div>
                </div>
                <span class="pill human">Humano</span>
              </div>
              <p class="body">Finalizei a trilha na serra hoje cedo. 12 km de subida com muita neblina e vista limpa no topo!</p>
              <div class="tags">#trilha #natureza #corrida</div>
            </article>
          </div>

          <button class="load-btn" id="loadMoreBtn" type="button">
            + Simular rolagem (injetar novos posts via DOM)
          </button>

          <div data-anti-ai-promo="true" style="position:fixed;bottom:0;left:0;right:0;background:#1D4ED8;color:#fff;padding:12px 16px;display:flex;align-items:center;justify-content:space-between;font-size:13px;">
            <span>Use a experiência completa: Abrir no app</span>
            <a href="https://play.google.com/store/apps" style="color:#fff;font-weight:700;text-decoration:none;">Abrir no app</a>
          </div>

          <script>
            var batch = 0;
            document.getElementById('loadMoreBtn').addEventListener('click', function() {
              batch++;
              var feed = document.getElementById('feed');

              var aiPost = document.createElement('article');
              aiPost.setAttribute('data-anti-ai-post', 'true');
              aiPost.setAttribute('data-author', 'aiartdaily');
              aiPost.innerHTML =
                '<div class="header">' +
                  '<div class="user">' +
                    '<div class="avatar">AD</div>' +
                    '<div><div class="name">AI Art Daily #' + batch + '</div><div class="handle">@aiartdaily • Agora</div></div>' +
                  '</div>' +
                  '<span class="pill ai">Made with AI</span>' +
                '</div>' +
                '<p class="body">Novo post carregado dinamicamente! Teste em tempo real do MutationObserver.</p>' +
                '<div class="tags">#midjourney #aigenerated</div>';
              feed.appendChild(aiPost);

              var humanPost = document.createElement('article');
              humanPost.setAttribute('data-anti-ai-post', 'true');
              humanPost.setAttribute('data-author', 'cozinha.real');
              humanPost.innerHTML =
                '<div class="header">' +
                  '<div class="user">' +
                    '<div class="avatar">CR</div>' +
                    '<div><div class="name">Cozinha Real #' + batch + '</div><div class="handle">@cozinha.real • Agora</div></div>' +
                  '</div>' +
                  '<span class="pill human">Humano</span>' +
                '</div>' +
                '<p class="body">Receita rápida de pão de queijo crocante feita em casa em 25 minutos.</p>' +
                '<div class="tags">#receitas #caseiro</div>';
              feed.appendChild(humanPost);
            });
          </script>
        </body>
        </html>
    """.trimIndent()
}
