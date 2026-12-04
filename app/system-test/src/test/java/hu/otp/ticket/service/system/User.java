package hu.otp.ticket.service.system;

// NOTE: the seeded users of scenarios.md with their own card and token
record User(long id, String card, String token) {

    static final User U1000 = new User(1000, "C0001",
            "dGVzenQuYWxhZGFyQG90cG1vYmlsLmNvbSYxMDAwJkY2N0MyQkNCRkNGQTMwRkNDQjM2RjcyRENBMjJBODE3");

    static final User U2000 = new User(2000, "C0002",
            "dGVzenQuYmVuZWRla0BvdHBtb2JpbC5jb20mMjAwMCZGQURERkVBNTYyRjNDOTE0RENDODE5NTY2ODJEQjBGQw==");

    static final User U3000 = new User(3000, "C0003",
            "dGVzenQuY2VjaWxpYUBvdHBtb2JpbC5jb20mMzAwMCZFNjg1NjA4NzJCREIyREYyRkZFN0FEQzA5MTc1NTM3OA==");

    User withCard(String otherCard) {
        return new User(id, otherCard, token);
    }
}
