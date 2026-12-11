#!/usr/bin/env python3
"""
Prepara els fons de pantalla que es pugen des de HA (carpeta compartida per Samba).

    preparar-fons.py [/var/www/mobil/fons]

Cada imatge nova de la carpeta (JPG, PNG, HEIC de l'iPhone…) es gira bé (EXIF), es fa més
petita si cal (com a molt 1440x3200) i es desa com a f-<codi>.jpg, que és el nom que llegeix
generar-config-mobil. L'original es mou a /var/www/mobil/fons-originals (no s'esborra mai res).
Els fons generats (fons-01.jpg…) i els ja preparats (f-….jpg) no es toquen.

Cal: python3-pil i, per a les fotos HEIC, libheif-examples (heif-dec o heif-convert).
El llança systemd (preparar-fons.path) quan canvia alguna cosa a la carpeta.
"""
import hashlib
import os
import pwd
import re
import shutil
import subprocess
import sys
import tempfile
import time

from PIL import Image, ImageOps

FONS = sys.argv[1] if len(sys.argv) > 1 else "/var/www/mobil/fons"
ORIGINALS = os.path.join(os.path.dirname(FONS.rstrip("/")), "fons-originals")
MIDA_MAXIMA = (1440, 3200)
JA_PREPARAT = re.compile(r"^(fons-\d{2}|f-[0-9a-f]{10})\.jpg$")
HEIC = (".heic", ".heif")


def mida_estable(cami):
    """Espera que el fitxer no creixi (que s'hagi acabat de pujar)."""
    anterior = -1
    for _ in range(30):
        mida = os.path.getsize(cami)
        if mida == anterior and mida > 0:
            return True
        anterior = mida
        time.sleep(2)
    return False


def obrir(cami, temporal):
    if cami.lower().endswith(HEIC):
        eina = shutil.which("heif-dec") or shutil.which("heif-convert")
        if not eina:
            raise RuntimeError("falta libheif-examples per llegir fotos HEIC")
        png = os.path.join(temporal, "foto.png")
        subprocess.run([eina, cami, png], check=True, capture_output=True)
        return Image.open(png)
    return Image.open(cami)


def propietari():
    """Usuari de Samba (fons), perquè des de HA es puguin esborrar també els preparats."""
    try:
        usuari = pwd.getpwnam("fons")
        return usuari.pw_uid, usuari.pw_gid
    except KeyError:
        return None


def guardar_original(cami, prefix=""):
    os.makedirs(ORIGINALS, exist_ok=True)
    nom = time.strftime("%Y%m%d-%H%M%S-") + prefix + os.path.basename(cami)
    shutil.move(cami, os.path.join(ORIGINALS, nom))


def preparar(cami):
    with tempfile.TemporaryDirectory() as temporal:
        imatge = obrir(cami, temporal)
        imatge = ImageOps.exif_transpose(imatge).convert("RGB")
        imatge.thumbnail(MIDA_MAXIMA, Image.LANCZOS)
        sortida = os.path.join(temporal, "fons.jpg")
        imatge.save(sortida, quality=88, optimize=True, progressive=True)
        with open(sortida, "rb") as fitxer:
            codi = hashlib.sha256(fitxer.read()).hexdigest()[:10]
        desti = os.path.join(FONS, f"f-{codi}.jpg")
        shutil.copyfile(sortida, desti + ".tmp")
    os.chmod(desti + ".tmp", 0o644)
    ids = propietari()
    if ids:
        os.chown(desti + ".tmp", *ids)
    os.replace(desti + ".tmp", desti)
    return desti


def main():
    for nom in sorted(os.listdir(FONS)):
        cami = os.path.join(FONS, nom)
        if nom.startswith(".") or nom.endswith(".tmp") or not os.path.isfile(cami) or JA_PREPARAT.match(nom):
            continue
        if not mida_estable(cami):
            print(f"{nom}: encara s'està pujant, ho deixo per a la propera vegada")
            continue
        try:
            desti = preparar(cami)
            guardar_original(cami)
            print(f"{nom} → {os.path.basename(desti)}")
        except Exception as error:  # imatge malmesa o format desconegut
            guardar_original(cami, "no-valida-")
            print(f"{nom}: no és una imatge que es pugui fer servir ({error}); moguda a {ORIGINALS}")


if __name__ == "__main__":
    main()
