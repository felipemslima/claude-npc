-- descricao: Cozinha Exp Candy em varios potes ao mesmo tempo, em etapas (ex.: s e depois m)
-- autor: mod
-- autor_id:
-- parametros: "item:quantidade ..." em ordem, ex. "exp_candy_s:9 exp_candy_m:3"; no fim, opcional, "bau:x,y,z"
-- Os ingredientes tem de estar no inventario (pegue antes com chest).
-- le "item:quantidade" e "bau:x,y,z" sem padroes (o roteiro limita os padroes caros)
local function partes(texto, sep)
  local t, i = {}, 1
  while true do
    local a = string.find(texto, sep, i, true)
    if not a then
      if i <= string.len(texto) then table.insert(t, string.sub(texto, i)) end
      return t
    end
    if a > i then table.insert(t, string.sub(texto, i, a - 1)) end
    i = a + 1
  end
end

local etapas, bx, by, bz = {}, nil, nil, nil
for _, palavra in ipairs(partes(arg, " ")) do
  local campo = partes(palavra, ":")
  if campo[1] == "bau" and campo[2] then
    local c = partes(campo[2], ",")
    bx, by, bz = tonumber(c[1]), tonumber(c[2]), tonumber(c[3])
  elseif campo[1] and tonumber(campo[#campo]) then
    -- aceita "exp_candy_s:9" e "cobblemon:exp_candy_s:9"
    table.insert(etapas, { item = campo[#campo - 1], quantos = tonumber(campo[#campo]) })
  end
end
if #etapas == 0 then print('usage: "exp_candy_s:9 exp_candy_m:3 bau:x,y,z"') return end

local potes = {}
for _, b in ipairs(find_blocks("campfire", 24, 30)) do
  if pot_status(b.x, b.y, b.z) then table.insert(potes, b) end
end
if #potes == 0 then print("no cooking pot within 24 blocks") return end

local function conteudo(p)
  local ok, lista = see_inventory(p.x .. " " .. p.y .. " " .. p.z)
  if not ok then return false, false, "" end
  local pronto, carregado, marca = false, false, ""
  for _, s in ipairs(lista) do
    if s.slot == 0 then pronto = true elseif s.slot <= 9 then carregado = true end
    marca = marca .. s.slot .. "=" .. s.count .. " "
  end
  return pronto, carregado, marca
end

for _, etapa in ipairs(etapas) do
    local item, quantos = etapa.item, etapa.quantos
    local id = "cobblemon:" .. item
    local antes = count(id)
    local pedidos, parado, motivo, visto = 0, 0, nil, {}
    while true do
      local ocupados, mudou = 0, false
      for _, p in ipairs(potes) do
        local pronto, carregado, marca = conteudo(p)
        -- o que muda dentro do pote tambem e progresso (um lote grande demora)
        local chave = p.x .. " " .. p.y .. " " .. p.z
        if visto[chave] ~= marca then mudou = true visto[chave] = marca end
        if pronto and not carregado then
          if pot_take(p.x, p.y, p.z) then mudou = true end
          pronto, carregado = conteudo(p)
        end
        if carregado or pronto then
          ocupados = ocupados + 1
        elseif pedidos < quantos then
          local n = math.min(quantos - pedidos, math.max(1, math.ceil(quantos / #potes)))
          local tinha = count(id)
          local ok, porque = pot_load(id, n, p.x, p.y, p.z)
          if ok then
            -- o pote pode ter recebido menos do que o pedido, se faltou ingrediente
            local ok2, lista = see_inventory(p.x .. " " .. p.y .. " " .. p.z)
            local real = n
            if ok2 then
              for _, s in ipairs(lista) do if s.slot >= 1 and s.slot <= 9 then real = math.min(real, s.count) end end
            end
            pedidos = pedidos + real
            ocupados = ocupados + 1
            mudou = true
          else
            motivo = porque
          end
        end
      end
      local feitos = count(id) - antes
      if feitos >= quantos or ocupados == 0 then break end
      if mudou then parado = 0 else parado = parado + 1 end
      if parado > 36 then motivo = "a pot is not cooking (fire under it?)" break end
      wait(5)
    end
    local feitos = count(id) - antes
    print(item .. ": made " .. feitos .. " of " .. quantos .. (feitos < quantos and motivo and (" (" .. motivo .. ")") or ""))
    if bx and feitos > 0 then
      local ok, porque = chest("store", id, feitos, bx, by, bz)
      if not ok then print("could not store: " .. tostring(porque)) end
    end
end
