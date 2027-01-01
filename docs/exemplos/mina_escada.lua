-- descricao: Escada de mina em caracol, de onde o NPC esta ate uma altura (padrao -58), recolhendo minerios
-- autor: exemplo
-- Argumento opcional: a altura final (ex.: -58). Comece com o NPC no ponto da entrada.
-- Rodar de novo continua de onde ele parou. Precisa de limite_distancia_script=0 (ou grande) e,
-- para ir ate o fundo, de limites de acoes e minutos folgados ou 0.
local fundo = tonumber(arg) or -58
local dirs = { {1, 0}, {0, 1}, {-1, 0}, {0, -1} }
local VOLTA = 6          -- degraus em cada lado do caracol
local minerios, degraus, erro = 0, 0, nil

local function fluido(x, y, z)
  local id = block(x, y, z)
  return id == "water" or id == "lava" or id == "bubble_column"
end

local lados = { {1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1} }

-- quebrar este bloco abriria caminho para agua ou lava?
local function perigo(x, y, z)
  if fluido(x, y, z) then return true end
  for _, l in ipairs(lados) do
    if fluido(x + l[1], y + l[2], z + l[3]) then return true end
  end
  return false
end

local function vazio(id)
  return id == "air" or id == "cave_air"
end

-- quebra ate ficar vazio (cascalho e areia caem de novo no lugar)
local function abrir(x, y, z)
  for i = 1, 12 do
    if vazio(block(x, y, z)) then return true end
    local ok, motivo = mine(x, y, z)
    if not ok then
      erro = block(x, y, z) .. ": " .. tostring(motivo)
      return false
    end
    wait(0.25)
  end
  erro = "o bloco nao para de voltar"
  return false
end

local function catar(x, y, z)
  for _, l in ipairs(lados) do
    local a, b, c = x + l[1], y + l[2], z + l[3]
    local id = block(a, b, c)
    if string.find(id, "_ore", 1, true) and not perigo(a, b, c) then
      if mine(a, b, c) then minerios = minerios + 1 end
    end
  end
end

-- um degrau: abre 3 blocos de altura na frente, garante o piso e desce
local function degrau(x, y, z, d)
  local nx, nz = x + dirs[d][1], z + dirs[d][2]
  local ny = y - 1
  for h = 2, 0, -1 do
    if perigo(nx, ny + h, nz) then
      erro = "agua ou lava ao lado"
      return false
    end
  end
  local piso = block(nx, ny - 1, nz)
  if fluido(nx, ny - 1, nz) and piso ~= "water" then
    erro = "lava embaixo"
    return false
  end
  for h = 2, 0, -1 do
    if not abrir(nx, ny + h, nz) then return false end
  end
  if vazio(block(nx, ny - 1, nz)) or fluido(nx, ny - 1, nz) then
    -- caverna embaixo: poe um piso para nao cair
    local ok, motivo
    for _, bloco in ipairs({"cobblestone", "cobbled_deepslate", "dirt", "tuff", "andesite", "diorite", "granite"}) do
      ok, motivo = place(nx, ny - 1, nz, bloco)
      if ok then break end
    end
    if not ok then
      erro = "nao consegui por o piso: " .. tostring(motivo)
      return false
    end
  end
  local px, py, pz
  for tentativa = 1, 3 do
    move(nx, ny, nz)
    wait(0.5) -- assentar no degrau
    px, py, pz = pos()
    if px == nx and py == ny and pz == nz then break end
  end
  if px ~= nx or py ~= ny or pz ~= nz then
    erro = "nao consegui descer o degrau"
    return false
  end
  for h = 0, 2 do catar(nx, ny + h, nz) end
  return true
end

local direcao, naVolta = 1, 0
while true do
  local x, y, z = pos()
  if y <= fundo then break end
  local desceu = false
  for tentativa = 0, 3 do
    local d = (direcao - 1 + tentativa) % 4 + 1
    if degrau(x, y, z, d) then
      if d ~= direcao then direcao, naVolta = d, 0 end
      desceu = true
      break
    end
    local px, py, pz = pos()
    if px ~= x or py ~= y or pz ~= z then break end
  end
  if not desceu then break end
  degraus, naVolta, erro = degraus + 1, naVolta + 1, nil
  if naVolta >= VOLTA then direcao, naVolta = direcao % 4 + 1, 0 end
  if degraus % 20 == 0 then say("Mina: altura " .. (y - 1) .. ", minerios " .. minerios) end
end
local x, y, z = pos()
local resumo = "Mina parou em " .. x .. " " .. y .. " " .. z .. ": " .. degraus .. " degraus, " .. minerios .. " minerios"
if y > fundo and erro then resumo = resumo .. " (parei: " .. erro .. ")" end
print(resumo)
say(resumo)
