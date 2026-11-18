import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { API_ENDPOINTS } from '@/core/config/api-endpoints';
import { MyTransactionPayload, Transaction } from '@/core/models/transaction.model';
import { WalletService } from './wallet.service';

const TRANSACTION: Transaction = {
  id: 32,
  reference: 'transaction-32',
  type: 'DEPOSIT',
  status: 'SUCCESS',
  amount: 1_500,
  balanceAfter: 5_500,
  walletId: 7,
  description: null,
  counterparty: null,
  transferReference: null,
  reversedAt: null,
  reversalOfTransferReference: null,
  createdAt: '2026-10-28T10:00:00Z',
  ownerName: 'Awa Kone',
};

describe('WalletService', () => {
  let service: WalletService;
  let httpController: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    service = TestBed.inject(WalletService);
    httpController = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    vi.useRealTimers();
    httpController.verify();
  });

  it('posts a deposit to the authenticated user transactions endpoint', () => {
    const payload: MyTransactionPayload = {
      type: 'DEPOSIT',
      amount: 1_500,
      description: 'Cash deposit',
    };
    let result: Transaction | undefined;

    service.operate(payload).subscribe((transaction) => (result = transaction));

    const request = httpController.expectOne('/transaction-management-service/transactions/me');
    expect(request.request.method).toBe('POST');
    expect(request.request.body).toEqual(payload);
    request.flush(TRANSACTION);
    expect(result).toEqual(TRANSACTION);
  });

  it('posts a withdrawal to the authenticated user transactions endpoint', () => {
    const payload: MyTransactionPayload = { type: 'WITHDRAWAL', amount: 1_500 };
    const withdrawal: Transaction = { ...TRANSACTION, type: 'WITHDRAWAL' };
    let result: Transaction | undefined;

    service.operate(payload).subscribe((transaction) => (result = transaction));

    const request = httpController.expectOne('/transaction-management-service/transactions/me');
    expect(request.request.method).toBe('POST');
    expect(request.request.body).toEqual(payload);
    request.flush(withdrawal);
    expect(result).toEqual(withdrawal);
  });

  it('polls an accepted transaction until wallet processing completes', async () => {
    vi.useFakeTimers();
    const completedTransactions: Transaction[] = [];
    service.waitForCompletion(32).subscribe((transaction) => completedTransactions.push(transaction));
    await vi.advanceTimersByTimeAsync(0);

    const pendingRequest = httpController.expectOne(API_ENDPOINTS.transactions.byId(32));
    expect(pendingRequest.request.method).toBe('GET');
    pendingRequest.flush({ ...TRANSACTION, status: 'PENDING', balanceAfter: null });

    await vi.advanceTimersByTimeAsync(500);

    const completedRequest = httpController.expectOne(API_ENDPOINTS.transactions.byId(32));
    completedRequest.flush(TRANSACTION);

    expect(completedTransactions).toEqual([TRANSACTION]);
  });
});
