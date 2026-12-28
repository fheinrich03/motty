package dev.motty.ssh

/**
 * Test keys made with `ssh-keygen -N "motty test"` (OpenSSH 10.5), each with its public key.
 * They protect nothing and exist only for these tests.
 */
internal object EncryptedKeyFixtures {
    const val PASSPHRASE = "motty test"

    class Fixture(val privateKey: String, val publicKey: String)

    val ED25519_AES256_CTR = Fixture(
        """
        -----BEGIN OPENSSH PRIVATE KEY-----
        b3BlbnNzaC1rZXktdjEAAAAACmFlczI1Ni1jdHIAAAAGYmNyeXB0AAAAGAAAABCW8I/afv
        KtwGtFnXeA+uZ2AAAAGAAAAAEAAAAzAAAAC3NzaC1lZDI1NTE5AAAAIFLDwdiF7YaytLbM
        LcE8E2yDXYMaVRzoi68qUbcxvdRrAAAAkCWr0b10X+Hv6RRf20VIF160E8tPBK3wy8NCmr
        UaAaUuATltJFO60MLJg96X0SLjNmRMnGA8CgWIa//F4fbKdctMb584Kaa2pATBk/pmndch
        dFn38z9MHo4blZgpqJeukJhe1s4TZTdXneZZMB11Mp2Q7TdfFxHTjx+6OQAURQr3K0QC1j
        HL9uE6jGiVQZNbGw==
        -----END OPENSSH PRIVATE KEY-----
        """.trimIndent(),
        "ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIFLDwdiF7YaytLbMLcE8E2yDXYMaVRzoi68qUbcxvdRr",
    )

    val ED25519_AES256_GCM = Fixture(
        """
        -----BEGIN OPENSSH PRIVATE KEY-----
        b3BlbnNzaC1rZXktdjEAAAAAFmFlczI1Ni1nY21Ab3BlbnNzaC5jb20AAAAGYmNyeXB0AA
        AAGAAAABCu4maoegeFTLjZJIj3xzEUAAAAGAAAAAEAAAAzAAAAC3NzaC1lZDI1NTE5AAAA
        IBf//Q+BvjgAWNuvIoNap6gdOhfEap4RFO/euEzqwgjGAAAAkLFX/d88qp+wYmN8icqNFM
        GRLmk5y55YnuTO6ZXtvC1BTLeT3vjfsr0OTcn9CzXkNcTza3FCpFqaNVmZuM6J1v2ATZDk
        OeIl87w4KRcr/XWGpKn7xq+qnwFkRFuQGvo4VxnnVXtmUa4cW4rNIfydRsZahI+WYIaGsG
        qYn6aeOSQqMPvU/yVXd9Hp3A/JUaTZWGj0t646bvZR3x4RSuGcLD0=
        -----END OPENSSH PRIVATE KEY-----
        """.trimIndent(),
        "ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIBf//Q+BvjgAWNuvIoNap6gdOhfEap4RFO/euEzqwgjG",
    )

    val ED25519_CHACHA20_POLY1305 = Fixture(
        """
        -----BEGIN OPENSSH PRIVATE KEY-----
        b3BlbnNzaC1rZXktdjEAAAAAHWNoYWNoYTIwLXBvbHkxMzA1QG9wZW5zc2guY29tAAAABm
        JjcnlwdAAAABgAAAAQGOsR+Fo7sGlyzmMBXMrvyAAAABgAAAABAAAAMwAAAAtzc2gtZWQy
        NTUxOQAAACDg6j3TDF17qxYMyneO3Ovh/ITuQOGgYhujIQ0jBSFfzQAAAJCvw6DkpaYpNA
        ab031kEkFRF3eIZg69Eps7CmbiEeGtS9nAfj5SVfnKOOnl9emgXLdi3PZFC8qEMnWwiYto
        Hz1jRF4AY7EGttXe04kbBk3007oxlK+AqoyotBg0cq0BqQIY9ifi7s2YNPosZ+QiKt7iCk
        cj3Rw+ci1sUeBZyskMWYoZV3xP/WPO7V0d4jskVY1++S98sKTPlRLShsFjv/JB
        -----END OPENSSH PRIVATE KEY-----
        """.trimIndent(),
        "ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIODqPdMMXXurFgzKd47c6+H8hO5A4aBiG6MhDSMFIV/N",
    )

    val ECDSA_P256_AES256_CTR = Fixture(
        """
        -----BEGIN OPENSSH PRIVATE KEY-----
        b3BlbnNzaC1rZXktdjEAAAAACmFlczI1Ni1jdHIAAAAGYmNyeXB0AAAAGAAAABAWEV3N+8
        7YNERp7xAVkmCMAAAAGAAAAAEAAABoAAAAE2VjZHNhLXNoYTItbmlzdHAyNTYAAAAIbmlz
        dHAyNTYAAABBBNWaJ5TQhMeVpFh5twFDzJafyej8rYQFxJW0aMLQMGHdNwKx/argggwX9T
        HXDCqfsoe6a7dK8mO1rQ252Z+mn9oAAACgEwPJeXfqeOlj+bVgo4/GrVA7BIzudkXE0/5W
        ngnoFrF8RHhvboroABRsaE0LBqiMeaf/M4be034DmU8FGaKPU2T6Mw1pgvTXB9dW+atoj+
        MknM2bAViAVIV00uZftajd2NEfNbDNj1aDmD/NATAaaKbOz3VxAMnS/Vm8xa17XAU1LKPG
        7p+F3Mexnss4osDERZpmsn0lPO6UqEL0A7HXuw==
        -----END OPENSSH PRIVATE KEY-----
        """.trimIndent(),
        "ecdsa-sha2-nistp256 AAAAE2VjZHNhLXNoYTItbmlzdHAyNTYAAAAIbmlzdHAyNTYAAABBBNWaJ5TQhMeVpFh5twFDzJafyej8rYQFxJW0aMLQMGHdNwKx/argggwX9THXDCqfsoe6a7dK8mO1rQ252Z+mn9o=",
    )

    val RSA_AES256_CTR = Fixture(
        """
        -----BEGIN OPENSSH PRIVATE KEY-----
        b3BlbnNzaC1rZXktdjEAAAAACmFlczI1Ni1jdHIAAAAGYmNyeXB0AAAAGAAAABAv/WE76u
        EL3n7Dr36DSYMsAAAAGAAAAAEAAAEXAAAAB3NzaC1yc2EAAAADAQABAAABAQC8NxjcF2hx
        eRSC9PTlzIIPmr5hlO9Clq9k3MwNrIXi6bj2OLAz4SM8t8Yx5NBns3RIeV00E+6YQCqn4E
        p9vUixcja8Nl4o0uxhiP0IF1cCr4xJAMpLN6gTdtrg7pGaQmzQqTIbe7V8pyI++h6Ss5EK
        NNzFG695YbfGv09q5pwtTL53jBj5N+E1PAU0lzN/vtfKufbQ5mO1cZ1+xuAUrW53RMxMU9
        cibBzxlSPVd0bLJ7EfbbYs04AJHN3lk+vQsM0zK29nPbYmEV2lWK+4YCvxYH3Jor/eKmOT
        PIlMILHQxu2C46Le4qFuEx9mNZGoijwePGtalI3X1/marnAoKfQ/AAADwBntzaZxljbqJE
        oMB1Qh+l63iHTNgS1UWpaz6hm9C4gj8u/PGxlDDl5DWakncpoa8u0CFXICrUcfEp9nq6ey
        uQqIYSQPs0bzTVo9XxzuNk+zZbr1xi7M9nlOwvFD7nIpEPFMamS6x3Aa1093t3MS8Hy5OL
        uz0JyCDhu0KbSSy8Vg8QJMX4tT3P+qlA4XqVrfLQBD2DdgcgUDS7MVxcOddi0kBHlFGvlI
        AWsXXXewasB8xWmS/lASFOyjnl3YZZBYN4jaHOjr1bD53umggiuezzoaWzVHwBZlDiNidf
        xMvqU2DgDiaxVWerJ5eA3n0/hgHOh2KzmiSGA1NegCdhpNwnPH+g3jD7fs7FstmMhRvXiW
        1ZJeX2qU2sSFXTCqYJZzt7ikl0n5hTioYcNUYRl0U9qMmBr32/WhDGB2Komvysit7afMPB
        pWHVZswLBn0t0l3Pyoh43kNgfpQaM8UwHkZx22wUZDzGVvFf7BMKXdVCZlNcvKW1CTXBWI
        Bvt8KGooe4qjxIG+ImqVctOeIPOJ1GLn8PmSJOdNucPgwTFMr88fIOAL/t22HAoxPyFi1K
        ZZWCieFXvy0TYOsini9GmZ1lNMQ0b3Lm288h1IsP3FErSu78LAvSNwmXEnMV2XMCWsFX0F
        89+gdA2DtERTNsCP3JBocGI7FvFNuPp1bsy4LzQclDS5z8iYSgSMHP9csLWNSaU3omKzrg
        g06sH/pnrBq7EoWA69duc5Z6UHuj2vgh7liMh4JSc5Obi9ss5t6rFntxEH1pHBkTj1PU0P
        Urjzo/PYgSDrDViRqnmfkIQtd1+6mVguyfzng2YBelnFy/IQR6PCt58YaKqBSBcAciRVVw
        6ohVBQbnoULfwPmXAdzZZBKP+Op6V9w0nzsMahtvczm0HZVuKHTt3AQ/vUDUa2Imqul45N
        NK3u51T7CiJsE6gXxheS7cYBnLO2l1mzQ1wiT24eB+ySn02utYCThkwiPg1zkvoZgjumjs
        dNfxfG2Kcaf9UhbobeXDjbI1mc5tQNaaN0lSztr5MdgVn0Svnvj1ukGgFh6/Qae2e81FPn
        Vy1wSv7qTE1PDlmjznpxQ9LvpMLjfgc8QQbCVDyIZGrJ4Xwrfsw04L3nev/jgyF8tRl7Ri
        +UBnE0Y+B+FUz9JbhWjFQXseIRYbl54ia5h9VOSTklyfukA3lPqifz7BpRN5oiDDS5DHMD
        mUa7uJb1BlW2XE6YDrV4jROx95H0/1VmNWg8XjckarSx/z9FWSS7m4GF6mR+y64LDzwMyy
        p3fDEt2Q==
        -----END OPENSSH PRIVATE KEY-----
        """.trimIndent(),
        "ssh-rsa AAAAB3NzaC1yc2EAAAADAQABAAABAQC8NxjcF2hxeRSC9PTlzIIPmr5hlO9Clq9k3MwNrIXi6bj2OLAz4SM8t8Yx5NBns3RIeV00E+6YQCqn4Ep9vUixcja8Nl4o0uxhiP0IF1cCr4xJAMpLN6gTdtrg7pGaQmzQqTIbe7V8pyI++h6Ss5EKNNzFG695YbfGv09q5pwtTL53jBj5N+E1PAU0lzN/vtfKufbQ5mO1cZ1+xuAUrW53RMxMU9cibBzxlSPVd0bLJ7EfbbYs04AJHN3lk+vQsM0zK29nPbYmEV2lWK+4YCvxYH3Jor/eKmOTPIlMILHQxu2C46Le4qFuEx9mNZGoijwePGtalI3X1/marnAoKfQ/",
    )

    val RSA_PEM_AES128_CBC = Fixture(
        """
        -----BEGIN RSA PRIVATE KEY-----
        Proc-Type: 4,ENCRYPTED
        DEK-Info: AES-128-CBC,A60F86733CB8296305BDF6AAA198C6EA
        
        o5LATTW6AYtz2bqw9Il+pbdAiVzu6uTLqeZIEmCuja5Clz+rcFvhvbjuFMAzWLnm
        Bb30Eo2Wi5B3+WyeFuol9RF+xTqk4sQAY/eyKrOoStqQ1K8McK3v2v2mf0bKwrMe
        VpDtEfBfZTf10WfZIgAK7an2ow56Beda0avX9dTO8nYbHndgCXjeqZIAwvz20mAz
        cqTVOR3Fl3xsoRx7xMERTG6pTESMcedkAIFt+94qE2kiFZML/dapnrf66SNSFNsd
        N71UOjLag5BKZCnsuE5mfYwLJrL0Uw7BrrRpl+DUVP3RshAc/b8mNXdKS+HtQArj
        mXrQryeNGbd5X2jR66LlF35YNZuLJRihSdUttVdVyz+KA52unECZWAuUCUVVAXgo
        BgPDGy0USHM6jyQwVzVBl58ahNPuUfXKUtcfa0vNWEEduKzfOgPKWgx/bDDgJnhE
        ytxTyi9NpT32yLL56yfzdYz5FAvSIV0ZlvaSH2PFg85anbLFEzDSMmsv8rZGfAJg
        GxaOEB52BYLVCQbYSD57n/SrQIMHxQ6XNT3QxMcVcvmAel/Qz+OeW9D0qrLQdpYd
        R2cAYBOpo+p5cBwKzlDzkjNhAYYYAekiEMjez8S+ncKijUWAOMijsOxUnGECo/ri
        MIXG7qooNhphleBNjPZ25WsOFuDiXaKYmWlD2p/WMdjJYuu7Zn/ijrAaPqDawOOt
        Dik36ycgdIS2OXC/ZvvCGont/EeZ3XQF1E8eJXkAD0kpc26h9eyy6x92I6ZpZpYb
        5MVzi9sl6fUoW5yMcR+IMjyQ5LurBNo1RrDity968pHun6AmVH3rAoEqd3IxNjft
        cZzI71QP36A9FraNs7cREiE59OwCg8ZALVfbxa3gqW6WTiknuWJVk73JiPn5VpsH
        WeQU92F6kWstofZ8Yxtg8O+avi9I89v4AGNTwZmBg9ks7ICGMrFOhbIFEGybjZeP
        2HZ3vGwNH/8sHg4IFOmvxmONanOBEy1i8Nmil58YwVglrTlwuu85XgLB0chDiC/q
        EV0OECWpxBXC6dpzoZw0GRrIcr408biE/pzVh7lxCnrNNbl8y96nGtnbKhwA3S75
        pe69cz7MriWUOgRakrWcwSny4j20ygoh49cFwKLdt2x+W+m7v3pn9RP3DwETCl9K
        GI7rTP+DXlCmFPq9IS4jHI3Agw9m6N3vlh2ZCPgxa+zwBUFZcJW3sr0ne8wFyn6e
        x9YFdLvnZj3kS5Hf+UJCst1opYp9/iqzvFLcEyPO+hRw//MpppUbL61U86Wwtr7C
        +KAgf46niX6dw/tgdkH8k82+pP60TqiW4SOZIMukbFu2tmASt5iy6d6/Sq+F22hf
        QX3VegSzCADL29Aus4MiJFWNtRVUjmivlKSgdnPf7S8bBsXV0TyVUkVuPFTMUkKf
        VEM1swHO6D9HOoNh3FNspdPt5kQkpXxwyNo9QbaExYZgAarc4RiHjIPBLuNIhMYn
        nEW2twW+rf/skPYUIm1Zqk7knaxAddZsdsikTkAEJshguUWr8zjmCVrmPfdDjZXe
        GJnDXVjPBrZfopi5nW3X2r87vCGqwZEaMUkaWbK/AvrBu2nk+S5bdNUBep4oYgOQ
        -----END RSA PRIVATE KEY-----
        """.trimIndent(),
        "ssh-rsa AAAAB3NzaC1yc2EAAAADAQABAAABAQDfemlAIGSk50ZNXOT7bqQZH5hHkc0xvQcgdtbqGQt9MOpMZKxoF1nXWwhql8HfLCnVp7DjMcyIGZZL/Qgc9PfYR2m8WkTbgXngccbFUCP1m+Wx9OUE2wvGASdizyA6z0cG3HyhZgI/QghBHXjbmTGoMuC23LVXjJdpnvPxp67YYPKmETC+gNYJ45oE+L6VkhlH0GbFWEI3Z08j+aU0uN8SS+Ikpa6QdxIBBGxo+2RTdVRgd+FuvWZPi9jbMJecmfThwk4Wj0533R5MD5AN7TFheD3UVjnhtE/w0+NJayfxj1Vo3eJVy82yonGsHRll5A6YOqeyJdvbGk5KpwrydEoZ",
    )

    val ALL = listOf(
        "ed25519_aes256_ctr" to ED25519_AES256_CTR,
        "ed25519_aes256_gcm" to ED25519_AES256_GCM,
        "ed25519_chacha20_poly1305" to ED25519_CHACHA20_POLY1305,
        "ecdsa_p256_aes256_ctr" to ECDSA_P256_AES256_CTR,
        "rsa_aes256_ctr" to RSA_AES256_CTR,
        "rsa_pem_aes128_cbc" to RSA_PEM_AES128_CBC,
    )
}
