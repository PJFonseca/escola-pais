#!/usr/bin/env python3
"""
Exploração (só leitura) da API do SIGA (Edubox) com a conta do próprio encarregado.

Uso:
    SIGA_CRED=~/.config/escola-pais/siga.cred python3 tools/siga_explore.py

O ficheiro de credenciais (FORA do repositório, chmod 600) tem o formato:
    user=...
    pass=...

Imprime apenas a ESTRUTURA das respostas (nomes de campos e tipos), não os valores,
para facilitar partilhar resultados sem expor dados pessoais. Use --values para ver valores.
"""
import datetime as dt
import json
import os
import sys
import urllib.parse

import requests

CENTRAL = "https://siga.edubox.pt/api"
# Chave pública embutida no frontend oficial (ENVIRONMENT.API.AppKey).
APP_KEY = "8bb8a6fa-2653-4099-a2cc-0805feb7b4a9"
UA = "escola-pais-explorer/0.1 (+https://github.com/PJFonseca/escola-pais)"
SHOW_VALUES = "--values" in sys.argv


def load_cred():
    path = os.path.expanduser(os.environ.get("SIGA_CRED", ""))
    if not path or not os.path.isfile(path):
        sys.exit("Defina SIGA_CRED com o caminho do ficheiro de credenciais (fora do repositório).")
    cred = dict(l.strip().split("=", 1) for l in open(path) if "=" in l)
    return cred["user"], cred["pass"]


class Siga:
    def __init__(self):
        self.s = requests.Session()
        self.s.headers["User-Agent"] = UA
        self.node = None
        self.ui = None

    def login(self, user, password):
        r = self.s.post(f"{CENTRAL}/Login", headers={"X-API-Key": APP_KEY},
                        json={"username": user, "password": password,
                              "passwordIsPlaintext": True, "recaptchaResponse": None}, timeout=30)
        r.raise_for_status()
        ro = r.json().get("resultObject") or {}
        if ro.get("requiresAndIsMissingCaptcha"):
            sys.exit("O SIGA está a pedir reCAPTCHA. Faça login uma vez no browser e tente mais tarde.")
        r2 = self.s.get(ro["redirect"], timeout=30)
        url = urllib.parse.urlparse(r2.url)
        self.node = f"{url.scheme}://{url.netloc}"
        guid = urllib.parse.parse_qs(url.query)["guid"][0]
        a = self._ws("AutoLogin", {"Login": "", "AccessCode": "", "GUID": guid}, token="")
        self.ui = a["ResponseObject"]

    def _ws(self, method, params, token=None):
        tok = self.ui["AuthToken"] if token is None else token
        r = self.s.post(f"{self.node}/Services/WSSiga2020/SIGAService2020.svc/{method}",
                        json={"Token": tok, "Parameters": json.dumps(params)}, timeout=60)
        return r.json()

    def ws(self, method, params):
        if not method.startswith("GET_"):
            raise ValueError("Ferramenta só de leitura")
        return self._ws(method, params)

    def api(self, path, params=None):
        r = self.s.get(f"{self.node}/apis/{path}", params=params,
                       headers={"Authorization": f"Basic {self.ui['AuthToken']}"}, timeout=60)
        return r.json()

    def logout(self):
        if self.ui:
            self._ws("SIGA2020_Logout", {})


def shape(o, d=0, maxd=3):
    p = "  " * d
    if isinstance(o, dict):
        for k, v in list(o.items())[:40]:
            if isinstance(v, (dict, list)) and d < maxd:
                n = f"[{len(v)}]" if isinstance(v, list) else ""
                print(f"{p}{k}: {type(v).__name__}{n}")
                shape(v, d + 1, maxd)
            else:
                print(f"{p}{k}: " + (repr(str(v)[:60]) if SHOW_VALUES else type(v).__name__))
    elif isinstance(o, list) and o:
        shape(o[0], d, maxd)


def main():
    siga = Siga()
    siga.login(*load_cred())
    try:
        ui = siga.ui
        print("Node:", siga.node, "| menus:", [m.get("Path") for m in ui.get("MasterMenu", [])])
        today = dt.date.today()
        start = today.replace(day=1).isoformat() + "T00:00:00.000Z"
        end = (today + dt.timedelta(days=31)).isoformat() + "T00:00:00.000Z"
        for child, child_e in zip(ui["IdUserChilds"], ui["IdUserChildsEncrypted"]):
            ut = ui["UserExtra"]["UserToken"]
            calls = {
                "GET_UserUnits": lambda: siga.ws("GET_UserUnits", {"IdUserEncrypted": child_e, "UserToken": ut}),
                "GET_Year_UserFirmsMenus": lambda: siga.ws("GET_Year_UserFirmsMenus", {"IdUser": child, "IdSubUnit": -1}),
                "GET_DASHBOARD_Saldo": lambda: siga.ws("GET_DASHBOARD_Saldo", [child]),
                "GET_DASHBOARD_ScheduleSummary": lambda: siga.ws("GET_DASHBOARD_ScheduleSummary",
                    {"IdsUsers": [child], "IdSubUnidade": 2, "StartDate": start, "EndDate": end}),
                "CalendarGeneric": lambda: siga.api("requisitions/CalendarGeneric",
                    {"IdUserEncrypted": child_e, "IdSubUnit": 2, "Date": today.isoformat() + "T00:00:00.000Z",
                     "UserToken": ut, "IdSchool": ui["IdSchool"]}),
                "GET_Faturas": lambda: siga.ws("GET_Faturas", {"IdUser": child, "IdSchoolYear": ui["IdSchoolYear"],
                    "IdProject": ui["IdProject"], "IdComprovativoHeader": None}),
                "Notifications": lambda: siga.api("communications/UserNotifications/GetNotificationsByIdsUser",
                    {"idUser": child, "startDate": (today - dt.timedelta(days=90)).isoformat(), "endDate": today.isoformat()}),
            }
            for name, fn in calls.items():
                print(f"\n##### {name}")
                shape(fn())
    finally:
        siga.logout()


if __name__ == "__main__":
    main()
