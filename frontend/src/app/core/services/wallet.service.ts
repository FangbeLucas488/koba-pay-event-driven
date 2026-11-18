import { HttpClient } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { exhaustMap, filter, Observable, take, timeout, timer } from 'rxjs';

import { API_ENDPOINTS } from '@/core/config/api-endpoints';
import { MyTransactionPayload, Transaction } from '@/core/models/transaction.model';

const TRANSACTION_STATUS_POLL_INTERVAL_MS = 500;
const TRANSACTION_STATUS_TIMEOUT_MS = 30_000;

/** Client balance operations routed through transaction management. */
@Injectable({ providedIn: 'root' })
export class WalletService {
  private readonly http = inject(HttpClient);

  /** Performs a deposit or withdrawal on the authenticated user's wallet. */
  operate(payload: MyTransactionPayload): Observable<Transaction> {
    return this.http.post<Transaction>(API_ENDPOINTS.transactions.me, payload);
  }

  /** Polls the accepted transaction until wallet processing reaches a terminal status. */
  waitForCompletion(transactionId: number): Observable<Transaction> {
    return timer(0, TRANSACTION_STATUS_POLL_INTERVAL_MS).pipe(
      exhaustMap(() => this.http.get<Transaction>(API_ENDPOINTS.transactions.byId(transactionId))),
      filter((transaction) => transaction.status !== 'PENDING'),
      take(1),
      timeout({ first: TRANSACTION_STATUS_TIMEOUT_MS }),
    );
  }
}
