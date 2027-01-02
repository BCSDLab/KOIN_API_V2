package in.koreatech.koin.domain.user.service;

import static in.koreatech.koin.domain.user.model.UserType.*;

import java.time.LocalDateTime;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import in.koreatech.koin.domain.student.model.Student;
import in.koreatech.koin.domain.language.model.SupportedLanguage;
import in.koreatech.koin.global.auth.JwtProvider;
import in.koreatech.koin.common.event.UserDeleteEvent;
import in.koreatech.koin.common.event.UserMarketingAgreementEvent;
import in.koreatech.koin.common.event.UserRegisterEvent;
import in.koreatech.koin.admin.abtest.useragent.UserAgentInfo;
import in.koreatech.koin.domain.organization.repository.OrganizationRepository;
import in.koreatech.koin.domain.owner.repository.OwnerRepository;
import in.koreatech.koin.domain.student.repository.StudentRepository;
import in.koreatech.koin.domain.team.recruitment.service.TeamRecruitmentWithdrawalService;
import in.koreatech.koin.domain.team.recruitment.repository.TeamRecruitmentUserLockRepository;
import in.koreatech.koin.domain.timetableV2.repository.TimetableFrameRepositoryV2;
import in.koreatech.koin.domain.user.dto.UserFindIdByEmailRequest;
import in.koreatech.koin.domain.user.dto.UserFindIdBySmsRequest;
import in.koreatech.koin.domain.user.dto.UserFindLoginIdResponse;
import in.koreatech.koin.domain.user.dto.UserLoginRequest;
import in.koreatech.koin.domain.user.dto.UserLoginRequestV2;
import in.koreatech.koin.domain.user.dto.UserLoginResponse;
import in.koreatech.koin.domain.user.dto.UserLanguageResponse;
import in.koreatech.koin.domain.user.dto.UserLanguageUpdateRequest;
import in.koreatech.koin.domain.user.dto.UserRefreshTokenRequest;
import in.koreatech.koin.domain.user.dto.UserRefreshTokenResponse;
import in.koreatech.koin.domain.user.dto.UserRegisterRequest;
import in.koreatech.koin.domain.user.dto.UserResetPasswordByEmailRequest;
import in.koreatech.koin.domain.user.dto.UserResetPasswordBySmsRequest;
import in.koreatech.koin.domain.user.dto.UserProfileResponse;
import in.koreatech.koin.domain.user.dto.UserResponse;
import in.koreatech.koin.domain.user.dto.UserTypeResponse;
import in.koreatech.koin.domain.user.dto.UserUpdatePasswordRequest;
import in.koreatech.koin.domain.user.dto.UserUpdateRequest;
import in.koreatech.koin.domain.user.dto.UserUpdateResponse;
import in.koreatech.koin.domain.user.model.User;
import in.koreatech.koin.domain.user.repository.UserRepository;
import in.koreatech.koin.domain.user.verification.service.UserVerificationService;
import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class UserService {

    private final UserRepository userRepository;
    private final StudentRepository studentRepository;
    private final OwnerRepository ownerRepository;
    private final UserVerificationService userVerificationService;
    private final TimetableFrameRepositoryV2 timetableFrameRepositoryV2;
    private final ApplicationEventPublisher eventPublisher;
    private final UserValidationService userValidationService;
    private final RefreshTokenService refreshTokenService;
    private final JwtProvider jwtProvider;
    private final PasswordEncoder passwordEncoder;
    private final TeamRecruitmentWithdrawalService teamRecruitmentWithdrawalService;
    private final TeamRecruitmentUserLockRepository teamRecruitmentUserLockRepository;
    private final OrganizationRepository organizationRepository;

    public UserResponse getUser(Integer userId) {
        User user = userRepository.getById(userId);
        return UserResponse.from(user);
    }

    /** 회원 유형과 무관한 내 정보. 학생·총학생회는 학생 정보(학번·전공)를 포함한다. */
    public UserProfileResponse getProfile(Integer userId) {
        User user = userRepository.getById(userId);
        boolean canManageLostItemPickup = organizationRepository.existsByUserIdAndIsDeletedFalse(userId);
        if (user.isKoinStudent()) {
            Student student = studentRepository.getById(userId);
            return UserProfileResponse.from(student, canManageLostItemPickup);
        }
        return UserProfileResponse.from(user, canManageLostItemPickup);
    }

    public UserLanguageResponse getLanguage(Integer userId) {
        User user = userRepository.getById(userId);
        if (user.getPreferredLanguage() == null) {
            return new UserLanguageResponse(null);
        }
        return UserLanguageResponse.from(SupportedLanguage.fromStoredCode(user.getPreferredLanguage()));
    }

    @Transactional
    public UserLanguageResponse updateLanguage(Integer userId, UserLanguageUpdateRequest request) {
        SupportedLanguage language = SupportedLanguage.fromCode(request.language());
        User user = userRepository.getById(userId);
        user.changeLanguage(language);
        return UserLanguageResponse.from(language);
    }

    public UserTypeResponse getUserType(Integer userId) {
        User user = userRepository.getById(userId);
        return UserTypeResponse.from(user);
    }

    @Transactional
    public void registerUser(UserRegisterRequest request) {
        userValidationService.requireUniqueRegister(
            request.nickname(),
            request.phoneNumber(),
            request.email(),
            request.loginId()
        );
        User user = request.toUser(passwordEncoder);
        userRepository.save(user);
        if (request.marketingNotificationAgreement()) {
            eventPublisher.publishEvent(new UserMarketingAgreementEvent(user.getId()));
        }
        eventPublisher.publishEvent(new UserRegisterEvent(user.getPhoneNumber()));
        userVerificationService.consumeVerification(request.phoneNumber());
    }

    @Transactional
    public UserUpdateResponse updateUser(Integer userId, UserUpdateRequest request) {
        User user = userRepository.getById(userId);
        userValidationService.requireUniqueUpdate(
            request.nickname(),
            request.phoneNumber(),
            request.email(),
            user
        );
        user.update(request.email(), request.nickname(), request.name(), request.phoneNumber(), request.gender());
        user.updatePassword(passwordEncoder, request.password());
        return UserUpdateResponse.from(user);
    }

    @Transactional
    public void updatePassword(Integer userId, UserUpdatePasswordRequest request) {
        User user = userRepository.getById(userId);
        user.updatePassword(passwordEncoder, request.newPassword());
    }

    @Transactional
    public UserLoginResponse loginV2(UserLoginRequestV2 request, UserAgentInfo userAgentInfo) {
        User user = authenticate(request);
        return createLoginResponse(user, userAgentInfo);
    }

    @Transactional
    public User authenticate(UserLoginRequestV2 request) {
        User user;
        String loginId = request.loginId();
        if (loginId.matches("^\\d{11}$")) {
            user = userRepository.getByPhoneNumberAndUserTypeIn(loginId, KOIN_USER_TYPES);
        } else {
            user = userRepository.getByLoginIdAndUserTypeIn(loginId, KOIN_USER_TYPES);
        }
        user.requireSameLoginPw(passwordEncoder, request.loginPw());
        user.updateLastLoggedTime(LocalDateTime.now());
        return user;
    }

    @Transactional
    public UserLoginResponse login(UserLoginRequest request, UserAgentInfo userAgentInfo) {
        User user = userRepository.getByEmailAndUserTypeIn(request.email(), KOIN_USER_TYPES);
        user.requireSameLoginPw(passwordEncoder, request.password());
        userValidationService.checkUserAuthentication(request.email());
        return createLoginResponse(user, userAgentInfo);
    }

    private UserLoginResponse createLoginResponse(User user, UserAgentInfo userAgentInfo) {
        String accessToken = jwtProvider.createToken(user);
        String refreshToken = refreshTokenService.createRefreshToken(user.getId(), userAgentInfo.getType());
        user.updateLastLoggedTime(LocalDateTime.now());
        return UserLoginResponse.of(accessToken, refreshToken, user.getUserType().getValue());
    }

    @Transactional
    public void logout(Integer userId, UserAgentInfo userAgentInfo) {
        refreshTokenService.deleteRefreshToken(userId, userAgentInfo.getType());
    }

    public UserRefreshTokenResponse refresh(UserRefreshTokenRequest request, UserAgentInfo userAgentInfo) {
        Integer userId = refreshTokenService.extractUserId(request.refreshToken());
        refreshTokenService.verifyRefreshToken(userId, userAgentInfo.getType(), request.refreshToken());
        User user = userRepository.getById(userId);

        String accessToken = jwtProvider.createToken(user);
        return UserRefreshTokenResponse.of(accessToken, refreshTokenService.getRefreshToken(userId, userAgentInfo.getType()));
    }

    // 승인 완료를 기다린 뒤 생성된 알림까지 조회할 수 있도록 문장마다 최신 커밋을 읽는다.
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void withdraw(Integer userId) {
        teamRecruitmentUserLockRepository.lock(userId);
        User user = userRepository.getById(userId);
        teamRecruitmentWithdrawalService.prepareWithdrawal(userId);
        if (user.getUserType() == STUDENT) {
            timetableFrameRepositoryV2.deleteAllByUser(user);
            studentRepository.deleteByUserId(userId);
        } else if (user.getUserType() == OWNER) {
            ownerRepository.deleteByUserId(userId);
        }
        userRepository.delete(user);
        teamRecruitmentUserLockRepository.deleteByUserId(userId);
        eventPublisher.publishEvent(new UserDeleteEvent(user.getPhoneNumber(), user.getUserType()));
    }

    public UserFindLoginIdResponse findIdBySms(UserFindIdBySmsRequest request) {
        String phoneNumber = request.phoneNumber();
        User user = userRepository.getByPhoneNumberAndUserTypeIn(phoneNumber, KOIN_USER_TYPES);
        userVerificationService.consumeVerification(phoneNumber);
        return UserFindLoginIdResponse.from(user.getLoginId());
    }

    public UserFindLoginIdResponse findIdByEmail(UserFindIdByEmailRequest request) {
        String email = request.email();
        User user = userRepository.getByEmailAndUserTypeIn(email, KOIN_USER_TYPES);
        userVerificationService.consumeVerification(email);
        return UserFindLoginIdResponse.from(user.getLoginId());
    }

    @Transactional
    public void resetPasswordBySms(UserResetPasswordBySmsRequest request) {
        User user = userRepository.getByLoginIdAndUserTypeIn(request.loginId(), KOIN_USER_TYPES);
        user.requireSamePhoneNumber(request.phoneNumber());
        user.updatePassword(passwordEncoder, request.newPassword());
        userRepository.save(user);
        userVerificationService.consumeVerification(request.phoneNumber());
    }

    @Transactional
    public void resetPasswordByEmail(UserResetPasswordByEmailRequest request) {
        User user = userRepository.getByLoginIdAndUserTypeIn(request.loginId(), KOIN_USER_TYPES);
        user.requireSameEmail(request.email());
        user.updatePassword(passwordEncoder, request.newPassword());
        userRepository.save(user);
        userVerificationService.consumeVerification(request.email());
    }
}
