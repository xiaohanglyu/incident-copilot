package dev.xiaohanglyu.incidentcopilot.access.service;

import dev.xiaohanglyu.incidentcopilot.access.domain.AccountStatus;
import dev.xiaohanglyu.incidentcopilot.access.domain.ProvisionedUser;
import dev.xiaohanglyu.incidentcopilot.access.domain.VerifiedProfile;
import dev.xiaohanglyu.incidentcopilot.access.repository.UserRepository;
import org.springframework.stereotype.Component;

/**
 * Resolves a verified sign-in to a usable local account: provisions it just in time,
 * refuses a disabled one, and gives the bootstrap admin its one-time grant.
 */
@Component
public class AccountSignIn {

    private final UserRepository userRepository;
    private final BootstrapAdmin bootstrapAdmin;

    AccountSignIn(UserRepository userRepository, BootstrapAdmin bootstrapAdmin) {
        this.userRepository = userRepository;
        this.bootstrapAdmin = bootstrapAdmin;
    }

    /**
     * @return the account; its session version must be stored in the new session
     * @throws AccountDisabledException if the account is disabled; nothing was changed
     */
    public ProvisionedUser signIn(VerifiedProfile profile) {
        ProvisionedUser user = userRepository.provision(profile);
        if (user.status() == AccountStatus.DISABLED) {
            throw new AccountDisabledException();
        }
        bootstrapAdmin.grantIfEligible(profile, user.id());
        return user;
    }

    /** A disabled account tried to sign in. */
    public static class AccountDisabledException extends RuntimeException {

        public AccountDisabledException() {
            super("The account is disabled");
        }
    }
}
