// Dentro do fun atualizar() - so trocar essa parte da pasta:
gridNumeros.removeAllViews()
val blocos = historico.chunked(10)
val blocosParaMostrar = blocos.reversed() // coluna mais nova primeiro, na esquerda
for ((posExibicao, bloco) in blocosParaMostrar.withIndex()) {
    val indiceOriginal = blocos.size - 1 - posExibicao
    for ((posNaFileira, n) in bloco.withIndex()) {
        val quadro = FrameLayout(this).apply {
            layoutParams = GridLayout.LayoutParams(
                // CORRIGIDO: bloco = COLUNA, posicao na fileira = LINHA
                GridLayout.spec(posNaFileira, 1f),
                GridLayout.spec(posExibicao, 1f)
            ).apply { width = 0; height = GridLayout.LayoutParams.WRAP_CONTENT; setMargins(1, 4, 1, 4) }
        }
        val bola = TextView(this).apply {
            text = "$n"; setTextColor(Color.WHITE); textSize = 14f; setTypeface(null, Typeface.BOLD); gravity = Gravity.CENTER
            background = bolaFundo(n)
            layoutParams = FrameLayout.LayoutParams(78, 78, Gravity.CENTER)
        }
        quadro.addView(bola)
        if (indiceOriginal > 0) {
            val numeroDeBaixo = blocos[indiceOriginal - 1].getOrNull(posNaFileira)
            val acertou = if (numeroDeBaixo == null) true else colunaPadrao(n) != colunaPadrao(numeroDeBaixo)
            val marca = TextView(this).apply {
                text = if (acertou) "✓" else "✗"
                setTextColor(if (acertou) Color.parseColor("#00E676") else Color.parseColor("#FF1744"))
                textSize = 13f; setTypeface(null, Typeface.BOLD); gravity = Gravity.CENTER
                setShadowLayer(4f, 0f, 0f, Color.BLACK)
                layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.END)
            }
            quadro.addView(marca)
        }
        gridNumeros.addView(quadro)
    }
}
