# Baixa o reconhecimento de voz (whisper.cpp, MIT) e o modelo (OpenAI Whisper, MIT) para a pasta
# do usuario. Nada vai para dentro do jogo nem do repositorio. Use -Cpu para nao usar a placa NVIDIA.
param([switch]$Cpu, [string]$Pasta = (Join-Path $env:LOCALAPPDATA 'companheiro-voz'))
$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'
[Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12

$base = 'https://github.com/ggml-org/whisper.cpp/releases/download/b5907'
$nvidia = -not $Cpu -and $null -ne (Get-Command nvidia-smi -ErrorAction SilentlyContinue)
if ($nvidia) {
    $pacote = 'whisper-bin-win-cuda-12.4.0-x64.zip'
    $hash = '34f872ce724ca1ff0a4afca481853e5ee74250f8cb22153e499f953562846039'
    Write-Host 'Placa NVIDIA encontrada: baixando a versao com GPU (cerca de 700 MB).'
} else {
    $pacote = 'whisper-bin-x64.zip'
    $hash = 'ecca07b277d943e9b9f4712856a144b857271a6b333104e511e1988e80db582b'
    Write-Host 'Baixando a versao para processador (cerca de 9 MB).'
}
$modelo = 'ggml-small-q5_1.bin'
$urlModelo = "https://huggingface.co/ggerganov/whisper.cpp/resolve/5359861c739e955e79d9a303bcbc70fb988958b1/$modelo"
$hashModelo = 'ae85e4a935d7a567bd102fe55afc16bb595bdb618e11b2fc7591bc08120411bb'

function Get-Conferido($url, $destino, $esperado) {
    if ((Test-Path $destino) -and (Get-FileHash $destino -Algorithm SHA256).Hash -eq $esperado) { return }
    Invoke-WebRequest -Uri $url -OutFile "$destino.parte" -UseBasicParsing -UserAgent 'companheiro-voz'
    if ((Get-FileHash "$destino.parte" -Algorithm SHA256).Hash -ne $esperado) {
        Remove-Item "$destino.parte"
        throw "O arquivo baixado de $url nao confere (SHA-256). Nada foi instalado."
    }
    Move-Item -Force "$destino.parte" $destino
}

New-Item -ItemType Directory -Force $Pasta | Out-Null
$zip = Join-Path $Pasta $pacote
Get-Conferido "$base/$pacote" $zip $hash
Write-Host 'Baixando o modelo de portugues (cerca de 190 MB).'
Get-Conferido $urlModelo (Join-Path $Pasta $modelo) $hashModelo

$bin = Join-Path $Pasta 'whisper'
if (Test-Path $bin) { Remove-Item -Recurse -Force $bin }
Expand-Archive -Path $zip -DestinationPath $bin
Remove-Item $zip
$exe = Get-ChildItem $bin -Recurse -Filter 'whisper-cli.exe' | Select-Object -First 1
if (-not $exe) { throw 'whisper-cli.exe nao veio no pacote.' }
Write-Host "Pronto. Voz instalada em $Pasta"
