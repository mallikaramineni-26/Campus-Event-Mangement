package com.smartcampus.events.service;

import com.smartcampus.events.exception.*;
import com.smartcampus.events.model.*;
import com.smartcampus.events.repository.RegistrationRepository;
import com.smartcampus.events.util.QRCodeGenerator;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class RegistrationService {

    private final RegistrationRepository registrationRepository;
    private final EventService eventService;
    private final EmailService emailService;

    @Transactional
    public Registration registerForEvent(User student, Long eventId) {
        Event event = eventService.findById(eventId);

        if (!event.isRegistrationOpen()) {
            throw new RegistrationClosedException(event.getTitle());
        }
        if (!event.isSeatsAvailable()) {
            throw new SeatLimitExceededException(event.getTitle());
        }
        if (registrationRepository.existsByStudentAndEvent(student, event)) {
            throw new DuplicateRegistrationException(event.getTitle());
        }

        String ticketCode = "TKT-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        String qrContent = student.getId() + "-" + event.getId(); // User requirement: eventId + userId (we use userId-eventId or vice versa, but checking ticketCode is safer for QR scanning. Let's use ticketCode as QR content, or both? The prompt says "Generate unique QR code using eventId + userId". Let's use "ID:" + student.getId() + "-" + event.getId() as prompt asks, but wait, how do we find it on scan? Let's just use the ticketCode for the QR content as it uniquely identifies the registration, or maybe we can parse "studentId-eventId" on scan. Let's use ticketCode inside the QR for easier scanning, and generate another using eventId + userId for the qr string, wait, let's follow the prompt exactly: generate using eventId + userId. So the text is: eventId + "-" + studentId. Then on scan, we find the registration using these two IDs.)
        // Prompt says "eventId + userId".
        String qrText = event.getId() + "-" + student.getId();
        String qrCodeBase64 = QRCodeGenerator.generateQRCodeBase64(qrText);

        Registration registration = Registration.builder()
                .student(student)
                .event(event)
                .ticketCode(ticketCode)
                .status(RegistrationStatus.REGISTERED)
                .qrCode(qrCodeBase64)
                .build();

        eventService.incrementRegistrationCount(event);
        registration = registrationRepository.save(registration);

        emailService.sendRegistrationConfirmation(registration);

        return registration;
    }

    @Transactional
    public void cancelRegistration(User student, Long registrationId) {
        Registration reg = registrationRepository.findById(registrationId)
                .orElseThrow(() -> new ResourceNotFoundException("Registration", registrationId));

        if (!reg.getStudent().getId().equals(student.getId())) {
            throw new ResourceNotFoundException("Registration", registrationId);
        }
        if (reg.getStatus() == RegistrationStatus.CANCELLED) {
            throw new IllegalStateException("Registration is already cancelled.");
        }

        reg.setStatus(RegistrationStatus.CANCELLED);
        registrationRepository.save(reg);
        eventService.decrementRegistrationCount(reg.getEvent());
    }

    @Transactional
    public String processQrCheckIn(String qrContent) {
        // qrContent should be in the format: eventId-userId
        try {
            String[] parts = qrContent.split("-");
            if (parts.length != 2) {
                return "Invalid QR Code format.";
            }
            Long eventId = Long.parseLong(parts[0]);
            Long studentId = Long.parseLong(parts[1]);

            Event event = eventService.findById(eventId);
            User student = new User(); // We only need the ID to search, but actually findByStudentAndEvent requires User entity. 
            // We can just use a custom query or get the student from UserService, or just find by ticketCode if we used ticketCode. 
            // Wait, we need to fetch student or create a proxy. Let's just use registrationRepository.findByEventAndStudent.
            // Let's get all registrations for event and filter by studentId to avoid injecting UserService if not already injected.
            List<Registration> eventRegs = registrationRepository.findByEvent(event);
            Registration targetReg = eventRegs.stream()
                    .filter(r -> r.getStudent().getId().equals(studentId))
                    .findFirst()
                    .orElse(null);

            if (targetReg == null) {
                return "Registration not found for this event.";
            }

            if (targetReg.getStatus() != RegistrationStatus.REGISTERED) {
                return "Registration is cancelled.";
            }

            if (targetReg.isAttendanceStatus()) {
                return "Student already checked in!";
            }

            targetReg.setAttendanceStatus(true);
            registrationRepository.save(targetReg);
            return "Check-in successful!";
        } catch (Exception e) {
            return "Error processing QR code.";
        }
    }

    public List<Registration> findByStudent(User student) {
        return registrationRepository.findByStudentWithDetails(student);
    }

    public List<Registration> findByStudentActive(User student) {
        return registrationRepository.findByStudentAndStatus(student, RegistrationStatus.REGISTERED);
    }

    public List<Registration> findByEvent(Event event) {
        return registrationRepository.findByEvent(event);
    }

    public boolean isStudentRegistered(User student, Event event) {
        return registrationRepository.existsByStudentAndEvent(student, event);
    }

    public long countByEvent(Event event) {
        return registrationRepository.countByEventAndStatus(event, RegistrationStatus.REGISTERED);
    }

    public List<Object[]> countRegistrationsByEvent() {
        return registrationRepository.countRegistrationsByEvent(RegistrationStatus.REGISTERED);
    }

    public List<Object[]> countRegistrationsByDepartment() {
        return registrationRepository.countRegistrationsByDepartment(RegistrationStatus.REGISTERED);
    }

    public long countTotalRegistrations() {
        return registrationRepository.countTotalActiveRegistrations(RegistrationStatus.REGISTERED);
    }
}
