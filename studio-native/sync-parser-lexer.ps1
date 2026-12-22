# Refresh only the marked shared sections. Parser.lemon stays runnable on its own.
[CmdletBinding(SupportsShouldProcess)]
param()
$ErrorActionPreference = 'Stop'
$path = Join-Path $PSScriptRoot 'Parser.lemon'
$parser = [IO.File]::ReadAllText($path).Replace("`r`n", "`n")
$lexer = [IO.File]::ReadAllText((Join-Path $PSScriptRoot 'Lexer.lemon')).Replace("`r`n", "`n")
$types = $lexer.IndexOf('    enum TokenKind', [StringComparison]::Ordinal)
$methods = $lexer.IndexOf('    String tokenName', [StringComparison]::Ordinal)
$entry = $lexer.IndexOf('    void main()', [StringComparison]::Ordinal)
if ($types -lt 0 -or $methods -le $types -or $entry -le $methods) { throw 'Unexpected Lexer.lemon layout' }
$sections = @{
    TYPES = $lexer.Substring($types, $methods - $types)
    LEXER = $lexer.Substring($methods, $entry - $methods)
}
foreach ($part in $sections.Keys) {
    $begin = "    // BEGIN SHARED $part`n"
    $end = "    // END SHARED $part`n"
    $i = $parser.IndexOf($begin, [StringComparison]::Ordinal)
    $j = $parser.IndexOf($end, [StringComparison]::Ordinal)
    if ($i -lt 0 -or $j -lt ($i + $begin.Length) -or
        $i -ne $parser.LastIndexOf($begin, [StringComparison]::Ordinal) -or
        $j -ne $parser.LastIndexOf($end, [StringComparison]::Ordinal)) { throw "Invalid $part markers" }
    $parser = $parser.Substring(0, $i + $begin.Length) + $sections[$part] + $parser.Substring($j)
}
if ($parser -cne [IO.File]::ReadAllText($path).Replace("`r`n", "`n") -and
    $PSCmdlet.ShouldProcess($path, 'Synchronize Lexer.lemon')) {
    [IO.File]::WriteAllText($path, $parser, [Text.UTF8Encoding]::new($false))
}

# Embed the parsed frontend in the standalone semantic example.
$semanticPath = Join-Path $PSScriptRoot 'Semantic.lemon'
$semantic = [IO.File]::ReadAllText($semanticPath).Replace("`r`n", "`n")
$from = $parser.IndexOf('    // BEGIN SHARED TYPES', [StringComparison]::Ordinal)
$until = $parser.IndexOf('    // Serialize the tree', [StringComparison]::Ordinal)
$begin = "    // BEGIN SHARED PARSER`n"
$end = "    // END SHARED PARSER`n"
$i = $semantic.IndexOf($begin, [StringComparison]::Ordinal)
$j = $semantic.IndexOf($end, [StringComparison]::Ordinal)
if ($from -lt 0 -or $until -le $from -or $i -lt 0 -or $j -lt ($i + $begin.Length) -or
    $i -ne $semantic.LastIndexOf($begin, [StringComparison]::Ordinal) -or
    $j -ne $semantic.LastIndexOf($end, [StringComparison]::Ordinal)) { throw 'Invalid shared parser markers' }
$updated = $semantic.Substring(0, $i + $begin.Length) + $parser.Substring($from, $until - $from) + $semantic.Substring($j)
if ($semantic -cne $updated -and $PSCmdlet.ShouldProcess($semanticPath, 'Synchronize Parser.lemon')) {
    [IO.File]::WriteAllText($semanticPath, $updated, [Text.UTF8Encoding]::new($false))
}

# Keep the IR generator standalone while sharing the complete semantic pass.
$irPath = Join-Path $PSScriptRoot 'GenerateIR.lemon'
$ir = [IO.File]::ReadAllText($irPath).Replace("`r`n", "`n")
$from = $updated.IndexOf('    struct Check', [StringComparison]::Ordinal)
$until = $updated.IndexOf('    void main()', [StringComparison]::Ordinal)
$begin = "    // BEGIN SHARED SEMANTIC`n"
$end = "    // END SHARED SEMANTIC`n"
$i = $ir.IndexOf($begin, [StringComparison]::Ordinal)
$j = $ir.IndexOf($end, [StringComparison]::Ordinal)
if ($from -lt 0 -or $until -le $from -or $i -lt 0 -or $j -lt ($i + $begin.Length) -or
    $i -ne $ir.LastIndexOf($begin, [StringComparison]::Ordinal) -or
    $j -ne $ir.LastIndexOf($end, [StringComparison]::Ordinal)) { throw 'Invalid shared semantic markers' }
$generated = $ir.Substring(0, $i + $begin.Length) + $updated.Substring($from, $until - $from) + $ir.Substring($j)
if ($ir -cne $generated -and $PSCmdlet.ShouldProcess($irPath, 'Synchronize Semantic.lemon')) {
    [IO.File]::WriteAllText($irPath, $generated, [Text.UTF8Encoding]::new($false))
}
