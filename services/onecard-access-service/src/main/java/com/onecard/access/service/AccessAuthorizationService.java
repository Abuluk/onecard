package com.onecard.access.service;

import com.onecard.access.dto.CardStatusDTO;
import com.onecard.access.api.dto.AccessPermissionDTO;
import com.onecard.access.api.dto.AccessPermissionStatus;
import com.onecard.access.entity.DoorAsset;
import com.onecard.access.dto.DoorGroupDTO;
import com.onecard.access.dto.DoorGroupDoorSetDTO;
import com.onecard.access.dto.DoorGroupMemberDTO;
import com.onecard.access.dto.DoorGroupQuery;
import com.onecard.access.dto.PersonnelCardDTO;
import com.onecard.access.dto.PersonnelCardUpdateDTO;
import com.onecard.access.dto.PersonnelDTO;
import com.onecard.access.dto.PersonnelQuery;
import com.onecard.access.dto.PersonnelStatusDTO;
import com.onecard.access.mapper.AccessAuthorizationMapper;
import com.onecard.access.mapper.AccessDoorPolicyMapper;
import com.onecard.access.mapper.AccessPermissionMapper;
import com.onecard.access.mapper.AccessOverviewMapper;
import com.onecard.access.mapper.AccessSnapshotRefreshMapper;
import com.onecard.access.mapper.PersonnelCredentialReferenceMapper;
import com.onecard.access.vo.AccessCardVO;
import com.onecard.access.vo.AccessPersonPageVO;
import com.onecard.access.vo.AccessPersonVO;
import com.onecard.access.vo.DoorGroupPageVO;
import com.onecard.access.vo.DoorGroupVO;
import com.onecard.access.vo.AccessOverviewVO;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class AccessAuthorizationService {

    private static final Set<String> PERSON_STATUS = Set.of("ACTIVE", "INACTIVE", "RETIRED");
    private static final Set<String> EMPLOYMENT_STATUS = Set.of("ACTIVE", "INACTIVE", "ON_LEAVE", "RETIRED");
    private static final Set<String> CARD_STATUS = Set.of("ACTIVE", "LOST", "RETIRED");

    private final AccessAuthorizationMapper mapper;
    private final AccessDoorPolicyMapper doorPolicyMapper;
    private final AccessPermissionMapper permissionMapper;
    private final PersonnelCredentialReferenceMapper credentialMapper;
    private final AccessSnapshotRefreshMapper refreshMapper;
    private final AccessPermissionSyncService permissionSyncService;
    private final AccessOverviewMapper overviewMapper;
    private final Clock clock;

    public AccessAuthorizationService(AccessAuthorizationMapper mapper, AccessDoorPolicyMapper doorPolicyMapper,
            AccessPermissionMapper permissionMapper, PersonnelCredentialReferenceMapper credentialMapper,
            AccessSnapshotRefreshMapper refreshMapper,
            AccessPermissionSyncService permissionSyncService, AccessOverviewMapper overviewMapper, Clock clock) {
        this.mapper = mapper;
        this.doorPolicyMapper = doorPolicyMapper;
        this.permissionMapper = permissionMapper;
        this.credentialMapper = credentialMapper;
        this.refreshMapper = refreshMapper;
        this.permissionSyncService = permissionSyncService;
        this.overviewMapper = overviewMapper;
        this.clock = clock;
    }

    public DoorGroupPageVO listGroups(String tenantId, DoorGroupQuery query) {
        return new DoorGroupPageVO(mapper.findGroups(tenantId, query), query.page(), query.size(),
                mapper.countGroups(tenantId, query));
    }

    public DoorGroupVO getGroup(String tenantId, String groupId) {
        DoorGroupVO group = mapper.findGroup(tenantId, groupId);
        if (group == null) throw new IllegalArgumentException("Door group does not exist");
        return group;
    }

    @Transactional
    public DoorGroupVO createGroup(String tenantId, DoorGroupDTO request) {
        String groupId = UUID.randomUUID().toString();
        mapper.insertGroup(groupId, tenantId, request, now());
        return getGroup(tenantId, groupId);
    }

    @Transactional
    public DoorGroupVO updateGroup(String tenantId, String groupId, DoorGroupDTO request) {
        mapper.updateGroup(tenantId, groupId, request, now());
        return getGroup(tenantId, groupId);
    }

    @Transactional
    public void retireGroup(String tenantId, String groupId) {
        DoorGroupVO group = getGroup(tenantId, groupId);
        mapper.updateGroupStatus(tenantId, groupId, "RETIRED", now());
        for (String personId : group.memberIds()) syncPersonAuthorization(tenantId, personId);
    }

    @Transactional
    public DoorGroupVO replaceDoors(String tenantId, String groupId, DoorGroupDoorSetDTO request) {
        DoorGroupVO group = getGroup(tenantId, groupId);
        if ("RETIRED".equals(group.status())) throw new IllegalArgumentException("Retired door group cannot be changed");
        List<String> doorIds = request.doorIds().stream().distinct().toList();
        for (String doorId : doorIds) {
            DoorAsset asset = doorPolicyMapper.findAssetForUpdate(tenantId, doorId);
            if (asset == null || asset.status() == DoorAsset.AssetStatus.RETIRED) {
                throw new IllegalArgumentException("Door group can only include existing, non-retired doors");
            }
        }
        mapper.replaceGroupDoors(tenantId, groupId, doorIds, now());
        syncGroupAuthorization(tenantId, groupId);
        return getGroup(tenantId, groupId);
    }

    @Transactional
    public void addMember(String tenantId, String groupId, DoorGroupMemberDTO request) {
        DoorGroupVO group = getGroup(tenantId, groupId);
        if ("RETIRED".equals(group.status())) throw new IllegalArgumentException("Retired door group cannot be changed");
        if (mapper.findPerson(tenantId, request.personId()) == null) throw new IllegalArgumentException("Personnel does not exist");
        mapper.addMember(tenantId, groupId, request.personId(), "standalone", now());
        syncGroupAuthorization(tenantId, groupId);
    }

    @Transactional
    public void removeMember(String tenantId, String groupId, String personId) {
        getGroup(tenantId, groupId);
        mapper.removeMember(tenantId, groupId, personId);
        syncPersonAuthorization(tenantId, personId);
        syncGroupAuthorization(tenantId, groupId);
    }

    public List<AccessPersonVO> listMembers(String tenantId, String groupId) {
        getGroup(tenantId, groupId);
        return mapper.findPeopleByGroup(tenantId, groupId);
    }

    public AccessPersonPageVO listPeople(String tenantId, PersonnelQuery query) {
        return new AccessPersonPageVO(mapper.findPeople(tenantId, query), query.page(), query.size(),
                mapper.countPeople(tenantId, query));
    }

    public AccessPersonVO getPerson(String tenantId, String personId) {
        AccessPersonVO person = mapper.findPerson(tenantId, personId);
        if (person == null) throw new IllegalArgumentException("Personnel does not exist");
        return person;
    }

    @Transactional
    public AccessPersonVO createPerson(String tenantId, PersonnelDTO request) {
        validateStatus(request.employmentStatus(), EMPLOYMENT_STATUS, "employmentStatus");
        mapper.insertPerson(tenantId, request, now());
        return getPerson(tenantId, request.personId());
    }

    @Transactional
    public AccessPersonVO updatePerson(String tenantId, String personId, PersonnelDTO request) {
        if (!personId.equals(request.personId())) throw new IllegalArgumentException("Person id cannot be changed");
        validateStatus(request.employmentStatus(), EMPLOYMENT_STATUS, "employmentStatus");
        getPerson(tenantId, personId);
        mapper.updatePerson(tenantId, personId, request, now());
        return getPerson(tenantId, personId);
    }

    @Transactional
    public void updatePersonStatus(String tenantId, String personId, PersonnelStatusDTO request) {
        validateStatus(request.status(), PERSON_STATUS, "status");
        getPerson(tenantId, personId);
        mapper.updatePersonStatus(tenantId, personId, request.status(), now());
        syncPersonAuthorization(tenantId, personId);
    }

    public List<AccessCardVO> listCards(String tenantId, String personId) {
        getPerson(tenantId, personId);
        return mapper.findCards(tenantId, personId);
    }

    @Transactional
    public AccessCardVO createCard(String tenantId, String personId, PersonnelCardDTO request) {
        getPerson(tenantId, personId);
        Instant validFrom = request.validFrom() == null ? now() : request.validFrom();
        if (request.validUntil() != null && !request.validUntil().isAfter(validFrom)) {
            throw new IllegalArgumentException("Card validity must end after it begins");
        }
        String cardId = UUID.randomUUID().toString();
        mapper.insertCard(cardId, tenantId, personId, request, validFrom, now());
        syncPersonAuthorization(tenantId, personId);
        return mapper.findCards(tenantId, personId).stream().filter(card -> card.cardId().equals(cardId)).findFirst()
                .orElseThrow(() -> new IllegalStateException("Created card cannot be read back"));
    }

    @Transactional
    public void updateCardStatus(String tenantId, String personId, String cardId, CardStatusDTO request) {
        validateStatus(request.status(), CARD_STATUS, "status");
        mapper.updateCardStatus(tenantId, personId, cardId, request.status(), now());
        syncPersonAuthorization(tenantId, personId);
    }

    @Transactional
    public AccessCardVO updateCard(String tenantId, String personId, String cardId, PersonnelCardUpdateDTO request) {
        getPerson(tenantId, personId);
        Instant validFrom = request.validFrom() == null ? now() : request.validFrom();
        if (request.validUntil() != null && !request.validUntil().isAfter(validFrom)) {
            throw new IllegalArgumentException("Card validity must end after it begins");
        }
        mapper.updateCard(tenantId, personId, cardId, request, validFrom, now());
        syncPersonAuthorization(tenantId, personId);
        return mapper.findCards(tenantId, personId).stream().filter(card -> card.cardId().equals(cardId)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Card does not exist"));
    }

    public AccessOverviewVO overview(String tenantId, Instant from, Instant to) {
        return new AccessOverviewVO(from, to,
                overviewMapper.countDoors(tenantId, "DRAFT") + overviewMapper.countDoors(tenantId, "APPROVED")
                        + overviewMapper.countDoors(tenantId, "PENDING_HARDWARE_SELECTION")
                        + overviewMapper.countDoors(tenantId, "RETIRED"),
                overviewMapper.countDoors(tenantId, "APPROVED"), overviewMapper.countDoors(tenantId, "RETIRED"),
                overviewMapper.countEvents(tenantId, "ACCEPTED", from, to),
                overviewMapper.countEvents(tenantId, "REJECTED", from, to));
    }

    private void syncGroupAuthorization(String tenantId, String groupId) {
        for (String personId : mapper.findMemberIds(tenantId, groupId)) syncPersonAuthorization(tenantId, personId);
    }

    private void syncPersonAuthorization(String tenantId, String personId) {
        Instant changedAt = now();
        var cards = mapper.findActiveCardReferences(tenantId, personId);
        List<String> groupIds = mapper.findActiveGroupIdsForPerson(tenantId, personId);
        List<AccessPermissionDTO> currentPermissions = permissionMapper.findForSubject(tenantId, "standalone", personId);
        Map<String, AccessPermissionDTO> currentByReference = currentPermissions.stream()
                .collect(Collectors.toMap(AccessPermissionDTO::permissionRef, Function.identity(), (left, right) -> left));
        Set<String> desiredReferences = new java.util.HashSet<>();
        for (String groupId : groupIds) {
            for (String doorId : mapper.findDoorIds(tenantId, groupId)) {
                DoorAsset asset = doorPolicyMapper.findAssetForUpdate(tenantId, doorId);
                if (asset == null || asset.status() == DoorAsset.AssetStatus.RETIRED) continue;
                String permissionRef = groupId + ":" + doorId;
                desiredReferences.add(permissionRef);
                Instant validUntil = Instant.parse("9999-12-31T23:59:59Z");
                AccessPermissionDTO current = currentByReference.get(permissionRef);
                long revision = current == null ? 1
                        : current.status() == AccessPermissionStatus.REVOKED
                                || !asset.securityZone().equals(current.scopeRef()) ? current.sourceRevision() + 1
                                : current.sourceRevision();
                Instant permissionValidFrom = current != null && current.status() == AccessPermissionStatus.ACTIVE
                        && asset.securityZone().equals(current.scopeRef()) ? current.validFrom() : changedAt;
                Instant permissionValidUntil = current != null && current.status() == AccessPermissionStatus.ACTIVE
                        && asset.securityZone().equals(current.scopeRef()) ? current.validUntil() : validUntil;
                permissionSyncService.synchronize(new AccessPermissionDTO(tenantId, "standalone", personId,
                        permissionRef, asset.securityZone(), revision, permissionValidFrom, permissionValidUntil,
                        AccessPermissionStatus.ACTIVE));
                refreshMapper.requestRefresh(tenantId, asset.securityZone(), changedAt);
            }
        }
        for (AccessPermissionDTO current : currentPermissions) {
            if (current.status() == AccessPermissionStatus.ACTIVE && !desiredReferences.contains(current.permissionRef())) {
                permissionSyncService.synchronize(new AccessPermissionDTO(current.tenantId(), current.sourceSystem(),
                        current.sourceSubjectRef(), current.permissionRef(), current.scopeRef(),
                        current.sourceRevision() + 1, current.validFrom(), current.validUntil(),
                        AccessPermissionStatus.REVOKED));
            }
        }
        for (var existing : credentialMapper.findForPerson(tenantId, "standalone", personId)) {
            credentialMapper.delete(tenantId, "standalone", personId, existing.scopeRef());
        }
        for (String groupId : groupIds) {
            for (String doorId : mapper.findDoorIds(tenantId, groupId)) {
                DoorAsset asset = doorPolicyMapper.findAssetForUpdate(tenantId, doorId);
                if (asset == null || asset.status() == DoorAsset.AssetStatus.RETIRED) continue;
                Instant validUntil = Instant.parse("9999-12-31T23:59:59Z");
                for (var card : cards) {
                    credentialMapper.upsertAdditional(tenantId, "standalone", personId, asset.securityZone(),
                            card.credentialRef(), card.validFrom(), card.validUntil() == null ? validUntil : card.validUntil(),
                            changedAt);
                }
            }
        }
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }

    private static void validateStatus(String status, Set<String> allowed, String field) {
        if (!allowed.contains(status)) throw new IllegalArgumentException("Unsupported " + field + " value");
    }
}
