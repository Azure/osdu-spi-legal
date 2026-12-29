/*
 * Copyright 2026 EPAM Systems, Inc
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy at http://www.apache.org/licenses/LICENSE-2.0
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and limitations.
 */
package org.opengroup.osdu.legal.tags.dataaccess;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;
import static org.mockito.AdditionalMatchers.aryEq;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Optional;
import org.junit.Before;
import org.junit.Test;
import org.opengroup.osdu.core.common.model.http.AppException;
import org.opengroup.osdu.core.common.model.legal.ListLegalTagArgs;
import org.opengroup.osdu.core.common.model.legal.LegalTag;
import org.opengroup.osdu.core.common.model.tenant.TenantInfo;
import org.opengroup.osdu.core.osm.core.model.Destination;
import org.opengroup.osdu.core.osm.core.service.Context;
import org.opengroup.osdu.core.osm.core.service.Transaction;
import org.opengroup.osdu.core.osm.core.translate.TranslatorRuntimeException;
import org.opengroup.osdu.core.osm.core.translate.ExceptionClassifier;
import org.opengroup.osdu.core.osm.core.translate.ExceptionClassifier.ExceptionClassification;
public class OsmLegalTagRepositoryTest {
  private Context context;
  private OsmLegalTagRepository repository;
  private ExceptionClassifier classifier;
  @Before public void setUp() {
    context = mock(Context.class);
    TenantInfo tenantInfo = new TenantInfo();
    tenantInfo.setName("osdu");
    tenantInfo.setDataPartitionId("osdu");
    classifier = mock(ExceptionClassifier.class);
    repository = new OsmLegalTagRepository(context, tenantInfo, classifier);
  }
  @Test public void get_shouldReadAllIdsInOneLookup() {
    long[] ids = {1L, 2L, 3L};
    when(context.getByIds(eq(LegalTag.class), any(Destination.class), aryEq(ids)))
        .thenReturn(Arrays.asList(legalTag(1L), legalTag(2L)));
    Collection<LegalTag> result = repository.get(ids);
    assertEquals(2, result.size());
    verify(context).getByIds(eq(LegalTag.class), any(Destination.class), aryEq(ids));
    verify(context, never()).getOne(any());
  }
  @Test public void get_shouldNotQueryForNullOrEmptyIds() {
    assertTrue(repository.get(null).isEmpty());
    assertTrue(repository.get(new long[0]).isEmpty());
    verifyNoInteractions(context);
  }
  private static LegalTag legalTag(long id) {
    LegalTag legalTag = new LegalTag();
    legalTag.setId(id);
    legalTag.setName("osdu-tag-" + id);
    return legalTag;
  }
  @Test public void create_commitsNewTagAndClosesTransaction() {
    Transaction transaction = mock(Transaction.class);
    LegalTag tag = legalTag(1L);
    when(context.beginTransaction(any())).thenReturn(transaction);
    when(context.findOne(any())).thenReturn(Optional.empty());
    when(context.createAndGet(any(), eq(tag))).thenReturn(tag);
    assertEquals(Long.valueOf(1L), repository.create(tag));
    verify(transaction).commitIfActive();
    verify(transaction).rollbackIfActive();
  }
  @Test public void create_rejectsDuplicateWithoutWriting() {
    Transaction transaction = mock(Transaction.class);
    when(context.beginTransaction(any())).thenReturn(transaction);
    when(context.findOne(any())).thenReturn(Optional.of(legalTag(1L)));
    assertThrows(AppException.class, () -> repository.create(legalTag(1L)));
    verify(context, never()).createAndGet(any(), any());
    verify(transaction, never()).commitIfActive();
    verify(transaction, atLeastOnce()).rollbackIfActive();
  }
  @Test public void create_rejectsInvalidInputBeforeOpeningTransaction() {
    assertThrows(NullPointerException.class, () -> repository.create(null));
    LegalTag invalid = new LegalTag();
    invalid.setId(null);
    assertThrows(NullPointerException.class, () -> repository.create(invalid));
    verifyNoInteractions(context);
  }
  @Test public void create_rollsBackWhenPersistenceFails() {
    Transaction transaction = mock(Transaction.class);
    RuntimeException failure = new IllegalStateException("persistence unavailable");
    when(context.beginTransaction(any())).thenReturn(transaction);
    when(context.findOne(any())).thenReturn(Optional.empty());
    when(context.createAndGet(any(), any())).thenThrow(failure);
    assertSame(failure, assertThrows(RuntimeException.class,
        () -> repository.create(legalTag(1L))));
    verify(transaction).rollbackIfActive();
    verify(transaction, never()).commitIfActive();
  }
  @Test public void create_classifiesConflictsAndPreservesOtherTranslatorErrors() {
    for (ExceptionClassification classification : new ExceptionClassification[] {
        ExceptionClassification.ALREADY_EXISTS, ExceptionClassification.CONFLICT, null}) {
      reset(context, classifier);
      Transaction transaction = mock(Transaction.class);
      TranslatorRuntimeException failure = new TranslatorRuntimeException("store failure");
      when(context.beginTransaction(any())).thenReturn(transaction);
      when(context.findOne(any())).thenReturn(Optional.empty());
      when(context.createAndGet(any(), any())).thenThrow(failure);
      when(classifier.classifyException(failure)).thenReturn(classification);
      if (classification == null) {
        assertSame(failure, assertThrows(TranslatorRuntimeException.class,
            () -> repository.create(legalTag(1L))));
      } else {
        assertThrows(AppException.class, () -> repository.create(legalTag(1L)));
      }
      verify(transaction).rollbackIfActive();
      verify(transaction, never()).commitIfActive();
    }
  }
  @Test public void update_commitsReturnedTag() {
    Transaction transaction = mock(Transaction.class);
    LegalTag tag = legalTag(2L);
    when(context.beginTransaction(any())).thenReturn(transaction);
    when(context.upsertAndGet(any(), eq(tag))).thenReturn(tag);
    assertSame(tag, repository.update(tag));
    verify(transaction).commitIfActive();
    verify(transaction).rollbackIfActive();
  }
  @Test public void update_nullDoesNotOpenTransaction() {
    assertNull(repository.update(null));
    verifyNoInteractions(context);
  }
  @Test public void update_failureRollsBackAndPropagates() {
    Transaction transaction = mock(Transaction.class);
    RuntimeException failure = new IllegalStateException("upsert unavailable");
    when(context.beginTransaction(any())).thenReturn(transaction);
    when(context.upsertAndGet(any(), any())).thenThrow(failure);
    assertSame(failure, assertThrows(RuntimeException.class,
        () -> repository.update(legalTag(2L))));
    verify(transaction).rollbackIfActive();
    verify(transaction, never()).commitIfActive();
  }
  @Test public void delete_usesTagId() {
    assertTrue(repository.delete(legalTag(3L)));
    verify(context).deleteById(eq(LegalTag.class), any(Destination.class), eq(3L));
  }
  @Test public void list_returnsResultsAndNormalizesMissingResults() {
    ListLegalTagArgs args = mock(ListLegalTagArgs.class);
    java.util.List<LegalTag> tags = Collections.singletonList(legalTag(4L));
    when(context.<LegalTag>getResultsAsList(any())).thenReturn(tags);
    assertSame(tags, repository.list(args));
    when(context.<LegalTag>getResultsAsList(any())).thenReturn(Collections.emptyList());
    assertTrue(repository.list(args).isEmpty());
    when(context.<LegalTag>getResultsAsList(any())).thenReturn(null);
    assertTrue(repository.list(args).isEmpty());
  }
}
