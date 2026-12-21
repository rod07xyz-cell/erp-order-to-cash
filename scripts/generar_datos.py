"""
Simula un año (2026) de actividad comercial llamando a la API del mini-ERP.

No inserta nada directamente en la base: cada pedido, entrega, factura y cobro pasa
por la API, así que las reglas de negocio y los asientos contables se aplican igual
que en uso real (y algunos pedidos se rechazan por crédito, como pasaría de verdad).

Uso (con el backend arrancado y la base recién creada):
    pip install -r scripts/requirements.txt
    python scripts/generar_datos.py
    python scripts/generar_datos.py --api http://localhost:8080 --semilla 42

Con la misma semilla y una base vacía, los datos (y los ids) salen siempre iguales.
"""

from __future__ import annotations

import argparse
import heapq
import itertools
import json
import random
import sys
from collections import Counter, defaultdict
from dataclasses import dataclass, field
from datetime import date, timedelta
from decimal import Decimal

import requests
from faker import Faker

INICIO = date(2026, 1, 2)
FIN = date(2026, 12, 31)          # lo que caiga después queda pendiente (deuda viva)
NUM_CLIENTES = 60
NUM_PEDIDOS = 600

MESES = ["enero", "febrero", "marzo", "abril", "mayo", "junio", "julio", "agosto",
         "septiembre", "octubre", "noviembre", "diciembre"]

# Peso relativo de cada mes en el volumen de pedidos (agosto flojo, primavera y otoño fuertes)
ESTACIONALIDAD = {1: 0.8, 2: 0.9, 3: 1.1, 4: 1.1, 5: 1.2, 6: 1.1,
                  7: 0.9, 8: 0.4, 9: 1.1, 10: 1.2, 11: 1.3, 12: 0.9}


# --------------------------------------------------------------------------- modelo

@dataclass
class Cliente:
    id: int
    nombre: str
    dias_pago: int
    perfil: str               # PUNTUAL | TARDIO | MOROSO | RIESGO


@dataclass
class Factura:
    id: int
    cliente_id: int
    fecha: date
    vencimiento: date
    total: Decimal
    cobrado: Decimal = Decimal("0")
    cobro_programado: bool = False

    @property
    def pendiente(self) -> Decimal:
        return self.total - self.cobrado


@dataclass(order=True)
class Evento:
    fecha: date
    orden: int
    tipo: str = field(compare=False)
    datos: dict = field(compare=False, default_factory=dict)


class Api:
    """Envoltorio mínimo de requests: devuelve (código HTTP, JSON)."""

    def __init__(self, base: str):
        self.base = base.rstrip("/")
        self.s = requests.Session()

    def get(self, ruta: str):
        r = self.s.get(self.base + ruta, timeout=30)
        return r.status_code, r.json()

    def post(self, ruta: str, cuerpo: dict | None = None):
        r = self.s.post(self.base + ruta, json=cuerpo, timeout=30)
        return r.status_code, r.json()


# --------------------------------------------------------------------------- simulación

class Simulacion:
    def __init__(self, api: Api, semilla: int):
        self.api = api
        self.rnd = random.Random(semilla)
        self.fake = Faker("es_ES")
        self.fake.seed_instance(semilla)
        self.cola: list[Evento] = []
        self.contador = itertools.count()
        self.clientes: list[Cliente] = []
        self.facturas: dict[int, Factura] = {}
        self.facturas_por_cliente: dict[int, list[int]] = defaultdict(list)
        self.stats = Counter()
        self.rechazos: Counter = Counter()
        self.rechazos_cliente: Counter = Counter()
        self.incidencias: dict = {}

    # ---- utilidades
    def programar(self, fecha: date, tipo: str, **datos):
        if fecha <= FIN:
            heapq.heappush(self.cola, Evento(fecha, next(self.contador), tipo, datos))

    @staticmethod
    def dia_laborable(d: date) -> date:
        while d.weekday() >= 5:
            d += timedelta(days=1)
        return d

    # ---- maestros
    def crear_clientes(self):
        perfiles = ["PUNTUAL"] * 34 + ["TARDIO"] * 18 + ["MOROSO"] * 6 + ["RIESGO"] * 2
        self.rnd.shuffle(perfiles)
        for i, perfil in enumerate(perfiles):
            nombre = self.fake.unique.company()
            nif = "B" + "".join(str(self.rnd.randint(0, 9)) for _ in range(8))
            dias_pago = self.rnd.choice([30, 30, 30, 45, 60, 60, 90])
            limite = 3000 if perfil == "RIESGO" else self.rnd.choice([8000, 10000, 15000, 20000, 30000])
            codigo, r = self.api.post("/clientes", {
                "nombre": nombre, "nif": nif, "diasPago": dias_pago, "limiteCredito": limite})
            if codigo != 201:
                sys.exit(f"No se pudo crear el cliente {nombre}: {r}")
            self.clientes.append(Cliente(r["id"], nombre, dias_pago, perfil))
        print(f"  {len(self.clientes)} clientes creados")

    def leer_materiales(self):
        _, mats = self.api.get("/materiales")
        # Los baratos se piden más a menudo y en más cantidad
        self.materiales = [(m["id"], Decimal(str(m["precio"]))) for m in mats]
        self.pesos_material = [1 / float(p) ** 0.5 for _, p in self.materiales]

    # ---- plan de pedidos
    def planificar_pedidos(self):
        dias = [INICIO + timedelta(days=i) for i in range((date(2026, 12, 30) - INICIO).days + 1)]
        dias = [d for d in dias if d.weekday() < 5]
        pesos_dia = [ESTACIONALIDAD[d.month] for d in dias]
        pesos_cliente = [3 if c.perfil == "RIESGO" else self.rnd.uniform(0.5, 2.0) for c in self.clientes]
        for _ in range(NUM_PEDIDOS):
            d = self.rnd.choices(dias, pesos_dia)[0]
            c = self.rnd.choices(self.clientes, pesos_cliente)[0]
            self.programar(d, "PEDIDO", cliente=c)

    # ---- manejadores de eventos
    def pedido(self, fecha: date, cliente: Cliente):
        n_lineas = self.rnd.choices([1, 2, 3, 4, 5], [30, 30, 20, 12, 8])[0]
        mats = self.rnd.sample(range(len(self.materiales)), n_lineas)
        lineas = []
        for i in mats:
            mid, precio = self.materiales[i]
            maxima = 10 if precio < 100 else 4 if precio < 400 else 2
            lineas.append({"materialId": mid, "cantidad": self.rnd.randint(1, maxima)})
        codigo, r = self.api.post("/pedidos", {
            "clienteId": cliente.id, "fecha": fecha.isoformat(), "lineas": lineas})
        if codigo == 422:
            self.rechazos[r["codigo"]] += 1
            self.rechazos_cliente[f"{cliente.nombre} ({cliente.perfil})"] += 1
            if r["detalle"]["exposicionActual"] > 0:   # ejemplo para soporte: deuda acumulada
                self.incidencias.setdefault("INC-0001", {"cliente_id": cliente.id, "fecha": fecha.isoformat(),
                                                         "detalle": r["detalle"]})
            return
        if codigo != 201:
            sys.exit(f"Error inesperado creando pedido: {codigo} {r}")
        self.stats["pedidos"] += 1
        parcial = self.rnd.random() < 0.12
        f_entrega = self.dia_laborable(fecha + timedelta(days=self.rnd.randint(1, 5)))
        self.programar(f_entrega, "ENTREGA", pedido=r, cliente=cliente, parcial=parcial)

    def entrega(self, fecha: date, pedido: dict, cliente: Cliente, parcial: bool):
        cuerpo: dict = {"fecha": fecha.isoformat()}
        if parcial:
            lineas = [{"lineaPedidoId": l["id"], "cantidad": int(Decimal(str(l["cantidad"]))) // 2}
                      for l in pedido["lineas"] if Decimal(str(l["cantidad"])) >= 2]
            if lineas:
                cuerpo["lineas"] = lineas
        codigo, r = self.api.post(f"/pedidos/{pedido['id']}/entregas", cuerpo)
        if codigo != 201:
            self.rechazos[r.get("codigo", codigo)] += 1
            return
        self.stats["entregas"] += 1
        if "lineas" in cuerpo:  # quedó algo pendiente: segunda entrega más adelante
            self.stats["entregas_parciales"] += 1
            resto = self.dia_laborable(fecha + timedelta(days=self.rnd.randint(3, 10)))
            self.programar(resto, "ENTREGA", pedido=pedido, cliente=cliente, parcial=False)
        self.programar(fecha + timedelta(days=self.rnd.choice([0, 0, 1, 2])), "FACTURA",
                       entrega_id=r["id"], cliente=cliente)

    def factura(self, fecha: date, entrega_id: int, cliente: Cliente):
        codigo, r = self.api.post(f"/entregas/{entrega_id}/factura", {"fecha": fecha.isoformat()})
        if codigo != 201:
            self.rechazos[r.get("codigo", codigo)] += 1
            return
        self.stats["facturas"] += 1
        f = Factura(r["id"], cliente.id, fecha, date.fromisoformat(r["vencimiento"]), Decimal(str(r["total"])))
        self.facturas[f.id] = f
        self.facturas_por_cliente[cliente.id].append(f.id)
        self.programar_cobro(f, cliente)

    def programar_cobro(self, f: Factura, cliente: Cliente):
        p = cliente.perfil
        if p == "MOROSO" and self.rnd.random() < 0.5:
            return                                          # no paga nunca
        if p == "PUNTUAL":
            retraso = self.rnd.randint(-12, 4)
        elif p in ("TARDIO", "RIESGO"):
            retraso = self.rnd.randint(10, 70)
        else:
            retraso = self.rnd.randint(30, 120)
        fecha = max(f.fecha + timedelta(days=1), f.vencimiento + timedelta(days=retraso))
        if fecha > FIN:
            return
        f.cobro_programado = True
        if self.rnd.random() < 0.08:                         # paga en dos veces
            primera = (f.total * Decimal("0.6")).quantize(Decimal("0.01"))
            self.programar(fecha, "COBRO", factura_id=f.id, importe=primera)
            self.programar(fecha + timedelta(days=self.rnd.randint(10, 30)), "COBRO",
                           factura_id=f.id, importe=None)
        else:
            self.programar(fecha, "COBRO", factura_id=f.id, importe=None)

    def cobro(self, fecha: date, factura_id: int, importe: Decimal | None):
        f = self.facturas[factura_id]
        importe = f.pendiente if importe is None else importe
        if importe <= 0:
            return
        destino = f
        # INC-0003: a partir de octubre, una vez, el cobro se imputa por error a otra factura
        # del mismo cliente que no tiene pago previsto.
        if "INC-0003" not in self.incidencias and fecha >= date(2026, 10, 1):
            otras = [self.facturas[i] for i in self.facturas_por_cliente[f.cliente_id]
                     if i != f.id and not self.facturas[i].cobro_programado
                     and self.facturas[i].pendiente >= importe]
            if otras:
                destino = otras[0]
        codigo, r = self.api.post(f"/facturas/{destino.id}/cobros",
                                  {"fecha": fecha.isoformat(), "importe": float(importe)})
        if codigo != 201:
            self.rechazos[r.get("codigo", codigo)] += 1
            return
        destino.cobrado += importe
        self.stats["cobros"] += 1
        if destino is not f:
            self.incidencias["INC-0003"] = {"cliente_id": f.cliente_id, "cobro_id": r["id"],
                                            "factura_pagada_por_el_cliente": f.id,
                                            "factura_donde_se_imputo": destino.id,
                                            "importe": str(importe), "fecha": fecha.isoformat()}

    # ---- bucle principal
    def ejecutar(self):
        print("Creando maestros...")
        self.crear_clientes()
        self.leer_materiales()
        self.planificar_pedidos()
        print("Simulando 2026 día a día...")
        manejadores = {"PEDIDO": self.pedido, "ENTREGA": self.entrega,
                       "FACTURA": self.factura, "COBRO": self.cobro}
        mes = 0
        while self.cola:
            ev = heapq.heappop(self.cola)
            if ev.fecha.month != mes:
                mes = ev.fecha.month
                print(f"  {MESES[mes - 1]:<11} {self.stats['pedidos']:>4} pedidos y {self.stats['cobros']:>4} cobros acumulados")
            manejadores[ev.tipo](ev.fecha, **ev.datos)

    def resumen(self):
        pendiente = sum(f.pendiente for f in self.facturas.values())
        print("\nResumen")
        for k in ["pedidos", "entregas", "entregas_parciales", "facturas", "cobros"]:
            print(f"  {k:<20}{self.stats[k]:>6}")
        print(f"  {'rechazos':<20}{dict(self.rechazos)}")
        for nombre, n in self.rechazos_cliente.most_common(5):
            print(f"      {n:>3} × {nombre}")
        print(f"  {'facturado':<20}{sum(f.total for f in self.facturas.values()):>14,.2f} €")
        print(f"  {'pendiente de cobro':<20}{pendiente:>14,.2f} €")
        print("\nIncidencias sembradas para docs/incidencias.md:")
        print(json.dumps(self.incidencias, indent=2, ensure_ascii=False, default=str))


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--api", default="http://localhost:8080")
    ap.add_argument("--semilla", type=int, default=42)
    args = ap.parse_args()

    api = Api(args.api)
    try:
        _, existentes = api.get("/clientes")
    except requests.ConnectionError:
        sys.exit(f"No hay API en {args.api}. Arranca el backend: cd backend && mvn spring-boot:run")
    if existentes:
        sys.exit("La base ya tiene clientes. Para empezar de cero: docker compose down -v && docker compose up -d "
                 "y vuelve a arrancar el backend.")

    sim = Simulacion(api, args.semilla)
    sim.ejecutar()
    sim.resumen()


if __name__ == "__main__":
    main()
