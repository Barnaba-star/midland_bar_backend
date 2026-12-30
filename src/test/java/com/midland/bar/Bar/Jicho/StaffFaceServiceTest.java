package com.midland.bar.Bar.Jicho;

import com.midland.bar.Bar.Model.BarStaff;
import com.midland.bar.Setting.Model.Branch;
import com.midland.bar.Uaa.Model.User;
import com.midland.bar.Utils.Exceptions.BusinessException;
import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Team faces: no consent, no pictures; at most five; saying no deletes them all. */
class StaffFaceServiceTest {

    private StaffFaceRepository faces;
    private StaffFaceConsentRepository consents;
    private StoredFileRepository files;
    private StaffFaceService service;
    private String branch;
    private BarStaff staff;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        faces = mock(StaffFaceRepository.class);
        consents = mock(StaffFaceConsentRepository.class);
        files = mock(StoredFileRepository.class);
        EntityManager em = mock(EntityManager.class);
        TypedQuery<BarStaff> q = mock(TypedQuery.class);
        when(em.createQuery(anyString(), eq(BarStaff.class))).thenReturn(q);
        when(q.setParameter(anyString(), any())).thenReturn(q);
        staff = new BarStaff();
        staff.setFirstName("Amina");
        when(q.getResultStream()).thenAnswer(i -> Stream.of(staff));
        when(q.getResultList()).thenReturn(List.of(staff));
        service = new StaffFaceService(faces, consents, files, em, mock(com.midland.bar.Bar.Jicho.JichoLookService.class));

        Branch b = new Branch();
        branch = b.getUid();
        User u = new User();
        u.setUsername("ceo");
        u.setBranch(b);
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(u, null, List.of()));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private static MockMultipartFile jpg() {
        return new MockMultipartFile("file", "a.jpg", "image/jpeg", new byte[]{1, 2, 3});
    }

    private void agreed(boolean yes) {
        StaffFaceConsent c = new StaffFaceConsent();
        c.setBranchUid(branch);
        c.setStaffUid(staff.getUid());
        c.setAgreed(yes);
        when(consents.findByBranchUidAndStaffUid(branch, staff.getUid())).thenReturn(Optional.of(c));
    }

    @Test
    void noConsentNoPicture() {
        when(consents.findByBranchUidAndStaffUid(any(), any())).thenReturn(Optional.empty());
        assertThrows(BusinessException.class, () -> service.addFace(staff.getUid(), jpg()));
        verify(files, never()).save(any());
    }

    @Test
    void consentedPictureIsStoredInTheDatabaseOnly() {
        agreed(true);
        service.addFace(staff.getUid(), jpg());
        verify(files).save(argThat(f -> f.getName().startsWith("sxf-") && f.getData().length == 3));
        verify(faces).save(argThat(f -> f.getStaffUid().equals(staff.getUid()) && "ceo".equals(f.getCreatedBy())));
    }

    @Test
    void atMostFive() {
        agreed(true);
        when(faces.countByBranchUidAndStaffUidAndSourceKeyIsNull(branch, staff.getUid())).thenReturn(5L);
        assertThrows(BusinessException.class, () -> service.addFace(staff.getUid(), jpg()));
    }

    @Test
    void cameraFacesAreCountedApartAndGoWhenTheBossChangesTheirMind() {
        when(faces.countByBranchUidAndStaffUidAndSourceKeyIsNull(any(), any())).thenReturn(5L);
        assertTrue(service.addCameraFace(branch, "juma", "pic#0", new byte[]{1, 2}));
        verify(faces).save(argThat(f -> "pic#0".equals(f.getSourceKey()) && f.getFileName().startsWith("sxf-")));

        StaffFace old = new StaffFace();
        old.setFileName("sxf-9.jpg");
        when(faces.findByBranchUidAndSourceKey(branch, "pic#0")).thenReturn(List.of(old));
        when(files.existsById("sxf-9.jpg")).thenReturn(true);
        when(faces.countByBranchUidAndStaffUidAndSourceKeyIsNotNull(branch, "asha")).thenReturn(3L);
        assertFalse(service.addCameraFace(branch, "asha", "pic#0", new byte[]{1}));
        verify(files).deleteById("sxf-9.jpg");
        verify(faces).delete(old);
    }

    @Test
    void onlyPictures() {
        agreed(true);
        MockMultipartFile pdf = new MockMultipartFile("file", "a.pdf", "application/pdf", new byte[]{1});
        assertThrows(BusinessException.class, () -> service.addFace(staff.getUid(), pdf));
    }

    @Test
    void sayingNoDeletesEveryPicture() {
        agreed(true);
        StaffFace f1 = new StaffFace(), f2 = new StaffFace();
        f1.setFileName("sxf-1.jpg");
        f2.setFileName("sxf-2.jpg");
        when(faces.findByBranchUidAndStaffUidOrderByCreatedAtAsc(branch, staff.getUid())).thenReturn(List.of(f1, f2));
        when(files.existsById(anyString())).thenReturn(true);
        service.consent(staff.getUid(), false);
        verify(files).deleteById("sxf-1.jpg");
        verify(files).deleteById("sxf-2.jpg");
        verify(faces).delete(f1);
        verify(faces).delete(f2);
        verify(consents).save(argThat(c -> !c.getAgreed() && c.getWithdrawnAt() != null));
    }
}
