# ReconIQ demo

Run these in PowerShell, from this folder. Docker Desktop must be open.


```
Set-ExecutionPolicy -Scope Process Bypass -Force
```
## 1. Start

```powershell
.\demo.ps1 start
```

Wait for `Ready`: about 3 minutes from cold, under a minute if it is already running. Then open http://localhost:5173 and log in as `reviewer`. The password is
`KEYCLOAK_DEMO_REVIEWER_PASSWORD` in the `.env` file here.

## 2. Send four payments

```powershell
.\demo.ps1 send
```

| Payment | Gateway | Bank | What happens |
|---|---|---|---|
| OK | 1,051.32 | 1,051.32 | Matched |
| SPLIT | 10,000 | 6,000 + 4,000 | Matched as a split |
| FEE | 5,000 | 4,925 | Not matched: the agent explains it, a reviewer decides |
| SHORT | 8,000 | 6,500 | Not matched: the agent explains it, a reviewer decides |

**Do this 10 minutes before you present.** Phase 3 waits 30 seconds (180 normally). Gemini then takes
about 10 seconds a case, but longer when it is busy: the case waits and is tried again by itself. If it stays stuck, change
`GEMINI_MODEL` in `ai-service/.env` and run `.\demo.ps1 start`.

```powershell
.\demo.ps1 status
```

Both cases should say `PENDING_REVIEW`.

### Phase 6 (optional)

```powershell
.\demo.ps1 anomaly
```

One payment of 25,00,000 that matches on both sides. Phase 6 flags it as very large. See it under
**Investigations**, in the Anomalies part. The case then closes by itself, because Phase 5 checks only the model score
(0.58, under its 0.70 limit) and not the flag.

## 3. Show it on the dashboard

1. **Transactions:** every event in one format, and the match results.
2. **Investigations:** the reason the agent found, with its evidence.
3. **Review Queue**, open the **FEE** case: choose `FEE_WRITE_OFF`, write a note, **Approve**. The case is closed.
4. Open the **SHORT** case: write a note, **Reject**.
5. Log out, log in as `admin` (`KEYCLOAK_DEMO_ADMIN_PASSWORD`), open the **Audit** page: both decisions are there. Run
   the integrity check.

## Stop

```powershell
.\demo.ps1 stop
```

## If asked

- **When is Phase 6 used?** Only when a case comes with the numbers it scores. Phase 3 does not send them yet, so its cases
  are not scored. `.\demo.ps1 anomaly` shows it with one very large payment that matches perfectly.
- **What was Phase 6 trained on?** PaySim, a public set of simulated mobile payments, not on our own payments.
- **Discrepancy shows 0 in the queue:** Phase 3 sends 0 for unmatched cases. Phase 5 works out the real gap itself.
