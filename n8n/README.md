# Integración CRM → ERP con n8n

Cuando un lead del CRM pasa a **Ganado**, este workflow lo convierte en cliente y pedido
del ERP. Es una interfaz entre sistemas como las que se montan alrededor de SAP
(en SAP serían IDocs o servicios OData).

```
CRM (lead → "Ganado") ──POST──▶ n8n webhook ──▶ POST /clientes ──▶ POST /pedidos ──▶ respuesta al CRM
```

## Importarlo

1. En n8n: **Workflows → Import from file** → `n8n/lead-a-pedido.json`.
2. Revisa la URL de los dos nodos HTTP. `host.docker.internal:8080` sirve si n8n corre en
   Docker y el backend en tu ordenador; si n8n no está en Docker, usa `localhost:8080`.
   Si tu n8n está en la nube, no verá tu ordenador: tendrías que exponer la API (por ejemplo
   con un túnel de Cloudflare o ngrok).
3. Activa el workflow.

## Qué tiene que mandar el CRM

En el flujo del CRM (por ejemplo, la automatización que detecta el cambio de estado del
lead), añade una llamada HTTP al webhook con este cuerpo:

```json
{
  "empresa": "Clínica Dental Sonrisa S.L.",
  "nif": "B33123456",
  "diasPago": 30,
  "limiteCredito": 5000,
  "lineas": [
    { "materialId": 24, "cantidad": 10 },
    { "materialId": 23, "cantidad": 3 }
  ]
}
```

`diasPago` y `limiteCredito` son opcionales (por defecto, 30 días y 5.000 €).

## Cómo trata los casos raros

| Caso | Qué pasa |
|---|---|
| El cliente ya existe (mismo NIF) | El ERP responde 409 con su id y el pedido se crea para ese cliente |
| El pedido supera el crédito | El ERP responde 422 `CREDITO_EXCEDIDO` y el CRM recibe el motivo |
| El ERP no responde o falla el alta | El nodo «Id del cliente» lanza un error y la ejecución queda marcada en n8n |

## Probarlo sin CRM

```bash
curl -X POST http://localhost:5678/webhook/lead-ganado \
  -H "Content-Type: application/json" \
  -d '{"empresa":"Prueba n8n S.L.","nif":"B00000001","lineas":[{"materialId":3,"cantidad":2}]}'
```
