#!/usr/bin/env python3
"""
Genera fons de pantalla abstractes per al mòbil (1080x2400, JPG) a la carpeta indicada.

    generar-fons.py /var/www/mobil/fons

Cada fons té un nom fix (fons-01.jpg ... fons-12.jpg) i surt sempre igual,
així que es pot tornar a executar sense que canviïn. Cal: python3-pil python3-numpy.
Per afegir fons propis, n'hi ha prou de copiar imatges .jpg o .png a la mateixa carpeta.
"""
import math
import os
import sys

import numpy as np
from PIL import Image, ImageFilter

AMPLE, ALT = 1080, 2400

# Paletes: fons fosc + colors vius (artístic / futurista, no infantil).
PALETES = [
    ("#07040F", ["#FF2E88", "#00E5FF", "#FFB000", "#7C3AED"]),
    ("#020B14", ["#00F5D4", "#00BBF9", "#9B5DE5", "#F15BB5"]),
    ("#0B0710", ["#FF6B35", "#F7C59F", "#EF476F", "#7209B7"]),
    ("#03100A", ["#06D6A0", "#118AB2", "#FFD166", "#073B4C"]),
    ("#0A0A12", ["#4361EE", "#4CC9F0", "#B5179E", "#F72585"]),
    ("#100804", ["#FB8500", "#FFB703", "#219EBC", "#8ECAE6"]),
]


def color(hexa):
    hexa = hexa.lstrip("#")
    return np.array([int(hexa[i:i + 2], 16) for i in (0, 2, 4)], dtype=np.float32) / 255.0


def graella():
    y, x = np.mgrid[0:ALT, 0:AMPLE].astype(np.float32)
    return x / AMPLE, y / ALT


def gra(imatge, rng, forca=0.025):
    """Una mica de soroll perquè els degradats no facin franges."""
    return imatge + rng.normal(0, forca, imatge.shape).astype(np.float32)


def taques(rng, fons, colors):
    """Taques de llum difuses (com el fons provisional del Llançador)."""
    x, y = graella()
    img = np.zeros((ALT, AMPLE, 3), np.float32) + color(fons)
    for c in colors + rng.choice(colors, 2).tolist():
        cx, cy = rng.uniform(-0.1, 1.1), rng.uniform(0, 1)
        r = rng.uniform(0.6, 1.0)
        d = np.sqrt((x - cx) ** 2 + ((y - cy) * ALT / AMPLE / 1.4) ** 2)
        pes = np.clip(1 - d / r, 0, 1) ** 1.6 * rng.uniform(0.7, 0.95)
        img = img * (1 - pes[..., None]) + color(c) * pes[..., None]
    return img


def ones(rng, fons, colors):
    """Franges ondulades que baixen, cadascuna d'un color."""
    x, y = graella()
    img = np.zeros((ALT, AMPLE, 3), np.float32) + color(fons)
    n = 7
    for i in range(n):
        c = color(colors[i % len(colors)])
        base = 0.25 + i * 0.1
        fase = rng.uniform(0, 2 * math.pi)
        amp = rng.uniform(0.03, 0.08)
        linia = base + amp * np.sin(x * rng.uniform(4, 9) + fase) + 0.03 * np.sin(x * 17 + fase * 2)
        dins = np.clip((y - linia) * 60, 0, 1)
        llum = np.exp(-((y - linia) * 35) ** 2) * 0.6
        tint = 0.55 * (1 - i / n) + 0.25
        img = img * (1 - dins[..., None] * tint) + c * (dins[..., None] * tint) + c * llum[..., None] * 0.5
    return img


def orbites(rng, fons, colors):
    """Anells de llum al voltant d'un punt, com òrbites."""
    x, y = graella()
    img = np.zeros((ALT, AMPLE, 3), np.float32) + color(fons)
    cx, cy = rng.uniform(0.2, 0.8), rng.uniform(0.25, 0.45)
    d = np.sqrt((x - cx) ** 2 + ((y - cy) * ALT / AMPLE) ** 2)
    for i in range(9):
        r = 0.12 + i * rng.uniform(0.09, 0.13)
        gruix = rng.uniform(0.004, 0.012)
        anell = np.exp(-((d - r) / gruix) ** 2)
        c = color(colors[i % len(colors)])
        img += c * anell[..., None] * rng.uniform(0.5, 0.9)
    halo = np.exp(-(d / 0.35) ** 2)
    img += color(colors[0]) * halo[..., None] * 0.35
    return img


def malla(rng, fons, colors):
    """Degradat suau entre quatre colors, amb una mica de remolí."""
    x, y = graella()
    tx = x + 0.12 * np.sin(y * 5 + rng.uniform(0, 6))
    ty = y + 0.06 * np.sin(x * 4 + rng.uniform(0, 6))
    tx, ty = np.clip(tx, 0, 1)[..., None], np.clip(ty, 0, 1)[..., None]
    c = [color(k) for k in rng.permutation(colors)]
    img = (c[0] * (1 - tx) * (1 - ty) + c[1] * tx * (1 - ty) + c[2] * (1 - tx) * ty + c[3] * tx * ty)
    img = img * 0.7 + color(fons) * 0.3
    # Una llum suau a dalt, perquè no quedi pla.
    cx, cy = rng.uniform(0.2, 0.8), rng.uniform(0.1, 0.35)
    d = np.sqrt((x - cx) ** 2 + ((y - cy) * ALT / AMPLE) ** 2)
    img += c[rng.integers(4)] * (np.exp(-(d / 0.45) ** 2) * 0.45)[..., None]
    return img


def raigs(rng, fons, colors):
    """Raigs de llum en diagonal, estil neó."""
    x, y = graella()
    img = np.zeros((ALT, AMPLE, 3), np.float32) + color(fons)
    angle = rng.uniform(0.5, 1.0)
    u = x * math.cos(angle) + y * ALT / AMPLE * math.sin(angle) * 0.5
    for i in range(10):
        pos = rng.uniform(0, 1.6)
        gruix = rng.uniform(0.004, 0.05)
        raig = np.exp(-((u - pos) / gruix) ** 2)
        esvai = np.clip(1 - np.abs(y - rng.uniform(0.2, 0.8)) * 1.2, 0, 1)
        img += color(colors[i % len(colors)]) * (raig * esvai)[..., None] * rng.uniform(0.4, 0.9)
    return img


ESTILS = [taques, ones, orbites, malla, raigs, taques, ones, orbites, malla, raigs, taques, ones]


def main():
    desti = sys.argv[1] if len(sys.argv) > 1 else "."
    os.makedirs(desti, exist_ok=True)
    for i, estil in enumerate(ESTILS, start=1):
        rng = np.random.default_rng(1000 + i)
        fons, colors = PALETES[(i * 5) % len(PALETES)]
        img = estil(rng, fons, list(colors))
        img = gra(img, rng)
        imatge = Image.fromarray((np.clip(img, 0, 1) * 255).astype(np.uint8))
        imatge = imatge.filter(ImageFilter.GaussianBlur(1.2))
        nom = os.path.join(desti, f"fons-{i:02d}.jpg")
        imatge.save(nom, quality=90, optimize=True, progressive=True)
        print(nom)


if __name__ == "__main__":
    main()
