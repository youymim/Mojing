package cn.mojing.data

/** Deliberately small expression grammar. Never guess on unconsumed text. */
internal object MathText {
    /** Geometric suggestions only. The editor always shows the untouched result too. */
    fun suggest(symbols:List<OcrWord>):String {
        val alnum=symbols.filter { it.text.singleOrNull()?.isLetterOrDigit()==true }
        val height=alnum.maxOfOrNull { it.area.b-it.area.t } ?: 0.0
        val baseline=alnum.maxOfOrNull { it.area.b } ?: 0.0
        val text=StringBuilder()
        for((i,s) in symbols.withIndex()) {
            val a=s.area
            val next=symbols.getOrNull(i+1)
            val last=symbols.getOrNull(i-1)
            val h=a.b-a.t
            val c=s.text.singleOrNull()
            if(c==null || height<=0) { text.append(s.text);continue }
            if(c.isLetter() && next?.text in listOf("+","-","=") && next!=null &&
                minOf(a.r,next.area.r)-maxOf(a.l,next.area.l)>.9*(a.r-a.l)) continue
            if(c.isDigit() && last?.text?.lastOrNull()?.isLetterOrDigit()==true &&
                h<height*.8 && a.b<baseline-height*.25) {
                text.append('^')
            }
            val times=(c=='x' || c=='X') && last?.text?.lastOrNull()?.isDigit()==true &&
                next?.text?.firstOrNull()?.isDigit()==true && h<height*.8 && a.b<baseline-.07*height
            text.append(when {
                times->'×'
                c=='X' && h<height*.8->'x'
                else->c
            })
        }
        return text.toString()
    }
    fun latex(input:String):String?=runCatching {
        require(input.length in 1..240)
        val s=input.filterNot { it.isWhitespace() }.replace('−','-').replace('×','*')
            .replace('÷','/').replace("²","^2").replace("³","^3").replace("sqrt","√")
        if(s.startsWith('[') && s.endsWith(']')) {
            val rows=s.drop(1).dropLast(1).split(';').map { it.split(',') }
            require(rows.size in 1..6 && rows.first().size in 1..6 && rows.all { it.size==rows.first().size })
            "\\begin{bmatrix}"+rows.joinToString("\\\\") { row->
                row.joinToString(" & ") { cell->Parser(cell).parse() }
            }+"\\end{bmatrix}"
        } else Parser(s).parse()
    }.getOrNull()

    private class Parser(val text:String) {
        var i=0
        fun peek()=text.getOrNull(i) ?: '\u0000'
        fun eat(c:Char):Boolean { if(peek()!=c) return false;i++;return true }
        fun atom():String {
            if(eat('-')) return "-"+atom()
            if(eat('√')) return "\\sqrt{"+atom()+"}"
            if(eat('(')) {
                val a=sum()
                require(eat(')'))
                return "\\left("+a+"\\right)"
            }
            if(eat('π')) return "\\pi "
            if(peek() in 'a'..'z' || peek() in 'A'..'Z') return text[i++].toString()
            val start=i
            while(peek() in '0'..'9') i++
            require(i>start)
            if(eat('.')) {
                require(peek() in '0'..'9')
                while(peek() in '0'..'9') i++
            }
            return text.substring(start,i)
        }
        fun power():String {
            val a=atom()
            if(eat('^')) return a+"^{"+power()+"}"
            if(eat('_')) return a+"_{"+power()+"}"
            return a
        }
        fun product():String {
            var a=power()
            while(true) a=when {
                eat('/') -> "\\frac{"+a+"}{"+power()+"}"
                eat('*') -> a+"\\times "+power()
                peek().isLetter() || peek()=='(' || peek()=='√'-> a+" "+power()
                else->return a
            }
        }
        fun sum():String {
            var a=product()
            while(peek()=='+' || peek()=='-') a+=text[i++]+product()
            return a
        }
        fun parse():String {
            var a=sum()
            while(peek() in "=<>≤≥") {
                val token=text[i++]
                a+=when(token) { '≤'->"\\le ";'≥'->"\\ge ";else->token.toString() }+sum()
            }
            require(i==text.length)
            return a
        }
    }
}
